package org.allaymc.server.player;

import org.allaymc.api.player.OfflinePlayer;
import org.allaymc.api.player.Player;

import java.util.UUID;
import java.util.concurrent.ConcurrentMap;

/**
 * {@code AllayOfflinePlayer} keeps a lightweight UUID and last-known name while
 * consulting the online registry for live connection state. It does not retain a
 * {@link Player} reference, so disconnecting a player immediately makes
 * {@code getPlayer} return {@code null} without invalidating the identity object.
 *
 * <p>
 * The registry updates the volatile cached name when it learns a newer exact
 * login name. While the UUID is online, {@code getName} reads the active
 * connection's name instead, avoiding a stale name during a concurrent cache
 * update. A missing cached name remains {@code null}; this class never derives an
 * identity or name from an arbitrary input string.
 */
final class AllayOfflinePlayer implements OfflinePlayer {
    /**
     * {@code onlinePlayers} is the manager-owned concurrent registry consulted for
     * each live-state query rather than a retained connection reference.
     */
    private final ConcurrentMap<UUID, Player> onlinePlayers;
    /** Persistent identity key. */
    private final UUID uuid;
    /**
     * Last known original name, updated atomically by the owning identity registry.
     */
    private volatile String name;

    /**
     * Creates an identity view tied to the manager's live player registry. The
     * supplied name may be {@code null} when storage proves the UUID exists but
     * contains no name metadata.
     */
    AllayOfflinePlayer(UUID uuid, String name, ConcurrentMap<UUID, Player> onlinePlayers) {
        this.uuid = uuid;
        this.name = name;
        this.onlinePlayers = onlinePlayers;
    }

    /**
     * Updates the cached name only when a reliable non-null name is available.
     */
    void updateName(String name) {
        if (name != null) {
            this.name = name;
        }
    }

    /**
     * Returns the persistent UUID held by this identity view.
     */
    @Override
    public UUID getUniqueId() {
        return uuid;
    }

    /**
     * Returns the active connection name when online, otherwise the cached name.
     */
    @Override
    public String getName() {
        var onlinePlayer = onlinePlayers.get(uuid);
        return onlinePlayer != null ? onlinePlayer.getOriginName() : name;
    }

    /**
     * Returns whether the live registry currently contains this UUID.
     */
    @Override
    public boolean isOnline() {
        return onlinePlayers.containsKey(uuid);
    }

    /**
     * Returns the currently registered connection without retaining it after lookup.
     */
    @Override
    public Player getPlayer() {
        return onlinePlayers.get(uuid);
    }
}
