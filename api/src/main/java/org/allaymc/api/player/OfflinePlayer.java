package org.allaymc.api.player;

import java.util.UUID;

/**
 * {@code OfflinePlayer} represents a player identity independently of its current
 * connection. The identity can come from an online player, a bounded in-memory
 * cache, or persistent player storage; it does not imply that gameplay data has
 * been loaded.
 *
 * <p>
 * {@code getUniqueId} remains stable for the represented identity, while
 * {@code getName} returns the latest name known to this server or {@code null}
 * when no name is available. {@code isOnline} and {@code getPlayer} consult the
 * current online registry on every call, so the object does not retain a stale
 * connection after disconnection. A synchronous server lookup can return
 * {@code null} for an uncached identity even when persistent data exists; use the
 * asynchronous server lookup to resolve storage.
 */
public interface OfflinePlayer {

    /**
     * Returns the persistent UUID identifying this player, independent of
     * connection state or whether the player's gameplay data is loaded.
     */
    UUID getUniqueId();

    /**
     * Returns the latest exact name known to this server, or {@code null} when no
     * reliable name has been loaded for this UUID.
     */
    String getName();

    /**
     * Returns whether the current online registry contains this UUID at call time.
     */
    boolean isOnline();

    /**
     * Returns the live connection currently registered for this UUID, or
     * {@code null} when the player is offline. The returned connection can
     * disconnect immediately afterward, and callers must observe its normal
     * thread-affinity and lifecycle rules; this method does not pin the connection
     * online or make gameplay operations thread-safe.
     */
    Player getPlayer();
}
