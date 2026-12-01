package org.allaymc.server.player;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.extern.slf4j.Slf4j;
import org.allaymc.api.player.OfflinePlayer;
import org.allaymc.api.player.Player;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * {@code AllayOfflinePlayerRegistry} resolves lightweight player identities from
 * the online registry, bounded memory caches, and asynchronous player storage.
 * Synchronous methods stop after the memory caches, while asynchronous methods
 * send storage work to the server-owned executor.
 *
 * <p>
 * UUID entries retain identity objects rather than connections, and each object's
 * live methods consult the concurrent online registry. Exact-name entries retain
 * known aliases and mark collisions as ambiguous instead of choosing one UUID.
 * Both caches expire idle entries and cap their size; persistent index reads can
 * repopulate them without decoding gameplay NBT. Join-time index writes also use
 * the supplied executor, so registering a player never adds disk I/O to its caller.
 */
@Slf4j
final class AllayOfflinePlayerRegistry {
    // Cache limits bound memory while retaining frequently accessed identities for a day.
    /** Maximum cached identities retained by either lookup index. */
    private static final long MAXIMUM_CACHE_SIZE = 10_000;
    /** Maximum idle time before either in-memory identity index expires. */
    private static final long CACHE_IDLE_HOURS = 24;

    /** Concurrent live connection registry owned by the player manager. */
    private final ConcurrentMap<UUID, Player> onlinePlayers;
    /** Storage facade for lightweight identity metadata and player-file existence. */
    private final AllayPlayerStorage playerStorage;
    /** Resolves the server-owned executor after server construction completes. */
    private final Supplier<Executor> executorSupplier;
    /** Identifies the cache lifetime used to reject stale asynchronous identity writes later. */
    private final UUID registryRunId = UUID.randomUUID();
    /** Orders identity writes submitted by this registry instance before they reach storage. */
    private final AtomicLong identityRevision = new AtomicLong();
    /** Bounded UUID index of reusable identity views. */
    private final Cache<UUID, AllayOfflinePlayer> identitiesByUuid;
    /** Bounded exact-name index, including ambiguous-name markers. */
    private final Cache<String, NameResolution> identitiesByName;

    /**
     * Creates bounded memory indexes over the manager's live players and storage.
     * The executor supplier is evaluated only when join-time persistence or an
     * uncached asynchronous lookup needs background work.
     */
    AllayOfflinePlayerRegistry(
            ConcurrentMap<UUID, Player> onlinePlayers,
            AllayPlayerStorage playerStorage,
            Supplier<Executor> executorSupplier
    ) {
        this.onlinePlayers = onlinePlayers;
        this.playerStorage = playerStorage;
        this.executorSupplier = executorSupplier;
        this.identitiesByUuid = Caffeine.newBuilder()
                .maximumSize(MAXIMUM_CACHE_SIZE)
                .expireAfterAccess(CACHE_IDLE_HOURS, TimeUnit.HOURS)
                .build();
        this.identitiesByName = Caffeine.newBuilder()
                .maximumSize(MAXIMUM_CACHE_SIZE)
                .expireAfterAccess(CACHE_IDLE_HOURS, TimeUnit.HOURS)
                .build();
    }

    /**
     * Caches the joining player's current identity and persists its exact name
     * mapping on the server-owned background executor. The connection is already
     * published in {@code onlinePlayers}; only its UUID and original name are
     * retained, so later offline views do not retain the connection object.
     *
     * <p>
     * The in-memory update happens before persistence is submitted, allowing
     * synchronous callers to resolve the joining player without waiting for disk.
     * A rejected submission or failed index write is logged while the online
     * identity remains usable; a later asynchronous lookup reports index read
     * failures through its future rather than inventing a disk result.
     */
    void rememberOnlinePlayer(Player player) {
        var uuid = player.getLoginData().getUuid();
        if (onlinePlayers.get(uuid) != player) {
            return;
        }
        var name = player.getOriginName();
        cacheIdentity(uuid, name);
        var revision = identityRevision.incrementAndGet();

        try {
            CompletableFuture.runAsync(
                    () -> playerStorage.saveOfflinePlayerIdentity(uuid, name, registryRunId, revision),
                    executorSupplier.get()
            ).whenComplete((ignored, failure) -> {
                if (failure != null) {
                    log.error("Failed to persist identity for player {} ({})", name, uuid, failure);
                }
            });
        } catch (RejectedExecutionException exception) {
            log.error("Server executor rejected identity persistence for player {} ({})", name, uuid, exception);
        }
    }

    /**
     * Returns an online or cached UUID identity without storage access. A missing
     * result means only that this identity is absent from both bounded memory
     * indexes; persistent records require {@link #getOfflinePlayerAsync(UUID)}.
     */
    OfflinePlayer getOfflinePlayer(UUID uuid) {
        var onlinePlayer = onlinePlayers.get(uuid);
        if (onlinePlayer != null) {
            return onlineIdentity(onlinePlayer);
        }
        return identitiesByUuid.getIfPresent(uuid);
    }

    /**
     * Returns a unique online or cached identity whose original name exactly
     * matches the supplied string. Case is preserved; ambiguous or uncached names
     * return {@code null} without reading the persistent identity index.
     */
    OfflinePlayer getOfflinePlayer(String name) {
        var onlineMatch = findUniqueOnlinePlayer(name);
        if (onlineMatch != null) {
            return onlineMatch.ambiguous() ? null : onlineMatch.identity();
        }

        var resolution = identitiesByName.getIfPresent(name);
        return resolution == null || resolution.ambiguous() ? null : resolution.identity();
    }

    /**
     * Resolves a UUID from memory first, then checks its player file and identity
     * metadata on the supplied executor. A memory hit returns an already-completed
     * future without scheduling storage work; a miss submits only lightweight index
     * reads and updates the bounded cache after success.
     *
     * <p>
     * Missing files complete with {@code null}, while storage failures and executor
     * rejection complete exceptionally. Disk-backed completion runs on the supplied
     * executor, but memory hits can complete before this method returns, so callers
     * must not rely on one callback thread or block inside a completion callback.
     */
    CompletableFuture<OfflinePlayer> getOfflinePlayerAsync(UUID uuid) {
        var cached = getOfflinePlayer(uuid);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }

        try {
            return CompletableFuture.supplyAsync(
                            () -> playerStorage.readOfflinePlayerIdentity(uuid),
                            executorSupplier.get()
                    )
                    .thenApply(identity -> resolveAfterStorageRead(uuid, identity));
        } catch (RejectedExecutionException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /**
     * Resolves an exact name from memory first, then queries its direct hashed entry
     * in the lightweight name index on the supplied executor. Cached or uniquely
     * online names return completed futures without scheduling disk work.
     *
     * <p>
     * Ambiguous names and missing player files complete with {@code null}; storage
     * failures and executor rejection complete exceptionally. Disk-backed completion
     * occurs on the supplied executor, while cached callbacks may run inline, so
     * callers must not depend on callback thread identity or block in callbacks.
     */
    CompletableFuture<OfflinePlayer> getOfflinePlayerAsync(String name) {
        var onlineMatch = findUniqueOnlinePlayer(name);
        if (onlineMatch != null) {
            return CompletableFuture.completedFuture(onlineMatch.ambiguous() ? null : onlineMatch.identity());
        }

        var cachedName = identitiesByName.getIfPresent(name);
        if (cachedName != null) {
            return CompletableFuture.completedFuture(cachedName.ambiguous() ? null : cachedName.identity());
        }

        try {
            return CompletableFuture.supplyAsync(
                            () -> playerStorage.readOfflinePlayerIdentity(name),
                            executorSupplier.get()
                    )
                    .thenApply(identity -> resolveAfterStorageRead(null, identity));
        } catch (RejectedExecutionException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }

    /**
     * Finds exactly one online player with the supplied original name. A null result
     * means none are online; an ambiguity marker means duplicates exist, preventing
     * later cache or disk resolution from choosing an arbitrary UUID.
     */
    private NameResolution findUniqueOnlinePlayer(String name) {
        Player match = null;
        for (var player : onlinePlayers.values()) {
            if (!name.equals(player.getOriginName())) {
                continue;
            }
            if (match != null) {
                return new NameResolution(null, true);
            }
            match = player;
        }
        if (match == null) {
            return null;
        }
        return new NameResolution(
                onlineIdentity(match),
                false
        );
    }

    /**
     * Prefers a connection that joined during disk lookup, then caches the
     * lightweight identity returned by storage. UUID lookups reject mismatched
     * storage results before consulting the online map, preventing a faulty store
     * from substituting another player.
     *
     * <p>
     * A player can join while the background read is pending, so the current
     * connection wins over the older name snapshot read from disk. Otherwise the
     * result updates only bounded UUID/name caches; it never loads or retains
     * gameplay state.
     */
    private OfflinePlayer resolveAfterStorageRead(UUID requestedUuid, AllayPlayerStorage.OfflineIdentity identity) {
        if (identity == null) {
            return null;
        }

        if (requestedUuid != null && !requestedUuid.equals(identity.uuid())) {
            throw new IllegalStateException("Player storage returned an identity for a different UUID");
        }
        var onlinePlayer = onlinePlayers.get(identity.uuid());
        if (onlinePlayer != null) {
            return onlineIdentity(onlinePlayer);
        }
        return cacheIdentity(identity.uuid(), identity.name());
    }

    /**
     * Reuses a remembered identity for an online player or returns a transient view
     * during the brief interval before join registration updates the caches.
     */
    private AllayOfflinePlayer onlineIdentity(Player player) {
        var uuid = player.getLoginData().getUuid();
        var cached = identitiesByUuid.getIfPresent(uuid);
        return cached != null
                ? cached
                : new AllayOfflinePlayer(uuid, player.getOriginName(), onlinePlayers);
    }

    /**
     * Reuses the UUID view and records an exact name unless another UUID already
     * owns it; a known collision remains unresolved rather than selecting one.
     * Historical aliases keep pointing to the same mutable identity object, so a
     * rename changes {@code getName} without changing older unique lookups.
     *
     * <p>
     * The name index stores a collision marker when distinct UUIDs claim the same
     * exact spelling. The marker is retained until cache expiry, and the persistent
     * storage index independently preserves ambiguity beyond that bounded lifetime.
     */
    private AllayOfflinePlayer cacheIdentity(UUID uuid, String name) {
        var identity = identitiesByUuid.asMap().compute(uuid, (key, existing) -> {
            var result = existing != null ? existing : new AllayOfflinePlayer(key, null, onlinePlayers);
            result.updateName(name);
            return result;
        });

        if (name != null) {
            identitiesByName.asMap().compute(name, (key, previous) -> {
                if (previous == null || previous.ambiguous()) {
                    return previous == null ? new NameResolution(identity, false) : previous;
                }
                return previous.identity().getUniqueId().equals(uuid)
                        ? new NameResolution(identity, false)
                        : new NameResolution(null, true);
            });
        }
        return identity;
    }

    /**
     * {@code NameResolution} stores one exact-name identity or an explicit collision.
     *
     * @param identity uniquely resolved identity, or {@code null} when ambiguous
     * @param ambiguous whether multiple UUIDs have claimed this exact name
     */
    private record NameResolution(AllayOfflinePlayer identity, boolean ambiguous) {
    }
}
