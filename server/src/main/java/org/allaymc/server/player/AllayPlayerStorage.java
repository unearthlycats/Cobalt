package org.allaymc.server.player;

import org.allaymc.api.player.PlayerStorage;

import java.util.UUID;

/**
 * {@code AllayPlayerStorage} adds server lifecycle hooks to the player-storage
 * contract and supplies lightweight identity-index operations to the player
 * manager. Gameplay records remain owned by {@link PlayerStorage}; identity
 * lookups return only a UUID and a last-known exact name, never a restored entity.
 *
 * <p>
 * The player manager calls identity reads and writes on the server-owned virtual
 * thread executor, keeping file access away from its synchronous lookup methods.
 * Subclasses provide the index behavior appropriate to their persistence policy.
 * The lifecycle hooks retain their no-op defaults, while storage implementations
 * can override ticking and shutdown when they need maintenance or cleanup.
 *
 * @author daoge_cmd
 */
public abstract class AllayPlayerStorage implements PlayerStorage {
    /**
     * {@code OfflineIdentity} carries only the persistent UUID and latest known name.
     *
     * @param uuid persistent player identity key
     * @param name latest exact login name, or {@code null} when unavailable
     */
    record OfflineIdentity(UUID uuid, String name) {
    }

    /**
     * Accepts the current server tick without performing base storage maintenance.
     */
    public void tick(long currentTick) {
    }

    /**
     * Finishes base storage lifecycle handling without performing any cleanup work.
     */
    public void shutdown() {
    }

    /**
     * Reads lightweight identity metadata for a UUID only when the storage reports
     * an existing player file. The result does not validate or deserialize its
     * gameplay payload; storage failures propagate to the asynchronous caller.
     */
    abstract OfflineIdentity readOfflinePlayerIdentity(UUID uuid);

    /**
     * Resolves an exact, case-sensitive historical name only when it maps uniquely
     * to a UUID with an existing player file. Ambiguous, missing, or uncached names
     * return {@code null}; storage failures propagate to the asynchronous caller.
     */
    abstract OfflineIdentity readOfflinePlayerIdentity(String name);

    /**
     * Records the player's exact name in the lightweight identity index. Storage
     * implementations are invoked on a background executor and define their own
     * persistence and failure handling.
     */
    abstract void saveOfflinePlayerIdentity(UUID uuid, String name, UUID registryRunId, long revision);
}
