package org.allaymc.server.world.manager;

import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.Player;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.chunk.Chunk;
import org.allaymc.api.world.manager.ChunkManager;
import org.allaymc.server.AllayServer;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.allaymc.server.ServerSettings.WorldSettings.ChunkSendingStrategy.ASYNC;

/**
 * {@code ChunkLoaderHolderDeliveryTest} verifies asynchronous player chunk
 * delivery is ordered with viewer cleanup during holder removal.
 */
@ExtendWith(AllayTestExtension.class)
class ChunkLoaderHolderDeliveryTest {

    /**
     * Holds cleanup behind an in-flight chunk callback, then verifies removal is
     * requested only after that callback has submitted its entity traversal.
     * This protects mailbox ordering when a player leaves a chunk during async delivery.
     */
    @Test
    void removalWaitsForInFlightAsyncChunkDelivery() throws Exception {
        assertEquals(ASYNC, AllayServer.getSettings().worldSettings().chunkSendingStrategy());
        var chunkManager = mock(ChunkManager.class);
        var chunkLoader = mock(EntityPlayer.class);
        var player = mock(Player.class);
        var chunk = mock(Chunk.class);
        var dimension = mock(Dimension.class);
        var viewStarted = new CountDownLatch(1);
        var allowViewToReturn = new CountDownLatch(1);
        var events = new CopyOnWriteArrayList<String>();

        when(chunkLoader.isActualPlayer()).thenReturn(true);
        when(chunkLoader.getController()).thenReturn(player);
        when(chunkLoader.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
        when(chunkLoader.getChunkLoadingRadius()).thenReturn(0);
        when(chunkLoader.getChunkMaxSendCountPerTick()).thenReturn(1);
        when(chunkManager.getChunk(anyLong())).thenReturn(chunk);
        when(chunk.getX()).thenReturn(0);
        when(chunk.getZ()).thenReturn(0);
        doAnswer(invocation -> {
            events.add("view-start");
            viewStarted.countDown();
            boolean interrupted = false;
            while (true) {
                try {
                    allowViewToReturn.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            events.add("view-end");
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            return null;
        }).when(player).viewChunk(chunk);
        doAnswer(invocation -> {
            events.add("remove");
            return null;
        }).when(player).removeChunk(anyLong());

        var holder = new ChunkLoaderHolder(chunkManager, chunkLoader);
        CompletableFuture<Void> removal = null;
        try {
            holder.tick();
            assertTrue(viewStarted.await(5, TimeUnit.SECONDS));

            removal = CompletableFuture.runAsync(holder::onRemoved);
            assertFalse(removal.isDone());
            assertEquals(List.of("view-start"), List.copyOf(events));

            allowViewToReturn.countDown();
            removal.get(5, TimeUnit.SECONDS);
            assertEquals(List.of("view-start", "view-end", "remove"), List.copyOf(events));
        } finally {
            allowViewToReturn.countDown();
            if (removal == null || !removal.isDone()) {
                holder.onRemoved();
            }
        }
    }
}
