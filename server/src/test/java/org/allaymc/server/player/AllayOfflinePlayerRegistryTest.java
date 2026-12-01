package org.allaymc.server.player;

import org.allaymc.api.player.LoginData;
import org.allaymc.api.player.OfflinePlayer;
import org.allaymc.api.player.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@code AllayOfflinePlayerRegistryTest} protects memory-only lookup and live-state
 * behavior. It also verifies that uncached identity reads run on the supplied
 * executor rather than on the lookup caller.
 */
class AllayOfflinePlayerRegistryTest {
    /**
     * Test-only executor isolates storage-thread assertions and is shut down after each case.
     */
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> new Thread(task, "identity-storage-test"));

    /**
     * Stops the test executor after each case so no storage worker leaks into later tests.
     */
    @AfterEach
    void stopExecutor() {
        executor.shutdownNow();
    }

    /**
     * Caches an online identity, then removes its connection from the live map.
     * UUID and exact-name memory lookups must keep the identity while exposing no
     * stale player reference after disconnect.
     */
    @Test
    void cachedIdentitySurvivesDisconnectWithoutRetainingPlayer() throws Exception {
        var storage = mock(AllayPlayerStorage.class);
        var onlinePlayers = new ConcurrentHashMap<UUID, Player>();
        var registry = new AllayOfflinePlayerRegistry(onlinePlayers, storage, () -> executor);
        var uuid = UUID.randomUUID();
        var player = player(uuid, "Unearthly");
        var indexWriteThread = new AtomicReference<Thread>();
        var indexWriteFinished = new CountDownLatch(1);
        doAnswer(invocation -> {
            indexWriteThread.set(Thread.currentThread());
            indexWriteFinished.countDown();
            return null;
        }).when(storage).saveOfflinePlayerIdentity(eq(uuid), eq("Unearthly"), any(UUID.class), anyLong());
        onlinePlayers.put(uuid, player);

        var joinCaller = Thread.currentThread();
        registry.rememberOnlinePlayer(player);
        assertTrue(indexWriteFinished.await(5, TimeUnit.SECONDS));
        assertNotSame(joinCaller, indexWriteThread.get());
        assertEquals("identity-storage-test", indexWriteThread.get().getName());

        var offlineByUuid = registry.getOfflinePlayer(uuid);
        var offlineByName = registry.getOfflinePlayer("Unearthly");
        assertTrue(offlineByUuid.isOnline());
        assertSame(player, offlineByUuid.getPlayer());
        onlinePlayers.remove(uuid);

        assertSame(offlineByUuid, offlineByName);
        assertEquals(uuid, offlineByUuid.getUniqueId());
        assertEquals("Unearthly", offlineByUuid.getName());
        assertFalse(offlineByUuid.isOnline());
        assertNull(offlineByUuid.getPlayer());
        assertTrue(registry.getOfflinePlayerAsync(uuid).isDone());
        assertTrue(registry.getOfflinePlayerAsync("Unearthly").isDone());
        verify(storage, never()).readOfflinePlayerIdentity(any(UUID.class));
        verify(storage, never()).readOfflinePlayerIdentity(anyString());
    }

    /**
     * Completes an uncached lookup with {@code null} when storage has no identity.
     * The absence must not create an offline representation or persist fabricated
     * player data.
     */
    @Test
    void unknownAsyncIdentityCompletesWithNull() throws Exception {
        var storage = mock(AllayPlayerStorage.class);
        var registry = new AllayOfflinePlayerRegistry(
                new ConcurrentHashMap<>(),
                storage,
                () -> executor
        );

        assertNull(registry.getOfflinePlayerAsync(UUID.randomUUID()).get(5, TimeUnit.SECONDS));
    }

    /**
     * Learns a new name for the same UUID after reconnection. Both unique historical
     * aliases must return one identity object whose current name reflects the
     * latest login.
     */
    @Test
    void renamedIdentityUpdatesCurrentNameAndRetainsAlias() {
        var storage = mock(AllayPlayerStorage.class);
        var onlinePlayers = new ConcurrentHashMap<UUID, Player>();
        var registry = new AllayOfflinePlayerRegistry(onlinePlayers, storage, () -> executor);
        var uuid = UUID.randomUUID();
        var firstConnection = player(uuid, "OldName");
        onlinePlayers.put(uuid, firstConnection);
        registry.rememberOnlinePlayer(firstConnection);
        onlinePlayers.remove(uuid);

        var secondConnection = player(uuid, "NewName");
        onlinePlayers.put(uuid, secondConnection);
        registry.rememberOnlinePlayer(secondConnection);
        onlinePlayers.remove(uuid);

        var oldNameLookup = registry.getOfflinePlayer("OldName");
        var newNameLookup = registry.getOfflinePlayer("NewName");
        assertSame(oldNameLookup, newNameLookup);
        assertEquals("NewName", oldNameLookup.getName());
        assertFalse(oldNameLookup.isOnline());
    }

    /**
     * Holds the storage read after an async lookup is submitted. The call must
     * return an incomplete future immediately, and the storage operation must
     * execute on the executor thread before the identity enters memory.
     */
    @Test
    void uncachedLookupRunsStorageOnSuppliedExecutor() throws Exception {
        var storage = mock(AllayPlayerStorage.class);
        var uuid = UUID.randomUUID();
        var workerThread = new AtomicReference<Thread>();
        var storageStarted = new CountDownLatch(1);
        var allowStorageToFinish = new CountDownLatch(1);
        when(storage.readOfflinePlayerIdentity(uuid)).thenAnswer(invocation -> {
            workerThread.set(Thread.currentThread());
            storageStarted.countDown();
            assertTrue(allowStorageToFinish.await(5, TimeUnit.SECONDS));
            return new AllayPlayerStorage.OfflineIdentity(uuid, "Unearthly");
        });
        var registry = new AllayOfflinePlayerRegistry(
                new ConcurrentHashMap<>(),
                storage,
                () -> executor
        );

        var lookupCaller = Thread.currentThread();
        CompletableFuture<OfflinePlayer> future = registry.getOfflinePlayerAsync(uuid);
        assertTrue(storageStarted.await(5, TimeUnit.SECONDS));
        assertFalse(future.isDone());
        assertNotSame(lookupCaller, workerThread.get());
        assertEquals("identity-storage-test", workerThread.get().getName());

        allowStorageToFinish.countDown();
        var identity = future.get(5, TimeUnit.SECONDS);
        assertEquals(uuid, identity.getUniqueId());
        assertEquals("Unearthly", identity.getName());
        assertSame(identity, registry.getOfflinePlayer(uuid));
        verify(storage, times(1)).readOfflinePlayerIdentity(uuid);
    }

    /**
     * Resolves a previously indexed exact name away from the caller thread. The
     * cached result must then serve a later synchronous name lookup without
     * repeating storage access.
     */
    @Test
    void uncachedNameLookupRunsStorageOnSuppliedExecutor() throws Exception {
        var storage = mock(AllayPlayerStorage.class);
        var uuid = UUID.randomUUID();
        var workerThread = new AtomicReference<Thread>();
        when(storage.readOfflinePlayerIdentity("Unearthly")).thenAnswer(invocation -> {
            workerThread.set(Thread.currentThread());
            return new AllayPlayerStorage.OfflineIdentity(uuid, "Unearthly");
        });
        var registry = new AllayOfflinePlayerRegistry(
                new ConcurrentHashMap<>(),
                storage,
                () -> executor
        );

        var identity = registry.getOfflinePlayerAsync("Unearthly").get(5, TimeUnit.SECONDS);

        assertEquals(uuid, identity.getUniqueId());
        assertEquals("Unearthly", identity.getName());
        assertEquals("identity-storage-test", workerThread.get().getName());
        assertSame(identity, registry.getOfflinePlayer("Unearthly"));
        verify(storage, times(1)).readOfflinePlayerIdentity("Unearthly");
    }

    /**
     * Confirms that unknown synchronous UUID and name lookups stop at bounded
     * memory. Neither lookup may ask the storage facade to probe disk.
     */
    @Test
    void unknownSynchronousLookupsDoNotAccessStorage() {
        var storage = mock(AllayPlayerStorage.class);
        var registry = new AllayOfflinePlayerRegistry(
                new ConcurrentHashMap<>(),
                storage,
                () -> executor
        );

        assertNull(registry.getOfflinePlayer(UUID.randomUUID()));
        assertNull(registry.getOfflinePlayer("Unknown"));
        verifyNoInteractions(storage);
    }

    /**
     * Rejects duplicate exact names in the live registry instead of selecting the
     * first map entry. This protects both synchronous and asynchronous lookup from
     * resolving an ambiguous name to an arbitrary UUID.
     */
    @Test
    void duplicateOnlineNamesAreNotResolvedArbitrarily() throws Exception {
        var storage = mock(AllayPlayerStorage.class);
        var onlinePlayers = new ConcurrentHashMap<UUID, Player>();
        var registry = new AllayOfflinePlayerRegistry(onlinePlayers, storage, () -> executor);
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        onlinePlayers.put(first, player(first, "SharedName"));
        onlinePlayers.put(second, player(second, "SharedName"));

        assertNull(registry.getOfflinePlayer("SharedName"));
        assertNull(registry.getOfflinePlayerAsync("SharedName").get(5, TimeUnit.SECONDS));
        verifyNoInteractions(storage);
    }

    /**
     * Creates a minimal player mock with the UUID and original name used by the
     * identity registry, leaving all connection and entity behavior unstubbed.
     */
    private static Player player(UUID uuid, String name) {
        var loginData = mock(LoginData.class);
        when(loginData.getUuid()).thenReturn(uuid);
        var player = mock(Player.class);
        when(player.getLoginData()).thenReturn(loginData);
        when(player.getOriginName()).thenReturn(name);
        return player;
    }
}
