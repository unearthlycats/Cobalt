package org.allaymc.server.world;

import org.allaymc.api.eventbus.event.block.BlockPlaceEvent;
import org.allaymc.api.server.Server;
import org.allaymc.api.world.chunk.Chunk;
import org.allaymc.server.world.manager.AllayChunkManager;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.allaymc.api.block.type.BlockTypes.AIR;
import static org.allaymc.api.block.type.BlockTypes.DIRT;
import static org.allaymc.api.block.type.BlockTypes.STONE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * {@code AllayDimensionBlockPlacementEventTest} verifies block writes dispatch
 * placement events only for non-air states, leaving removals to interaction and
 * break event paths.
 */
@ExtendWith(AllayTestExtension.class)
class AllayDimensionBlockPlacementEventTest {

    /**
     * Replaces a solid block with air and confirms removal does not notify
     * placement listeners. This prevents a null player context from being
     * mistaken for a player placement during a break.
     */
    @Test
    void airReplacementDoesNotFireBlockPlaceEvent() {
        var chunkManager = mock(AllayChunkManager.class);
        var chunk = mock(Chunk.class);
        var dimension = mock(AllayDimension.class, CALLS_REAL_METHODS);
        doReturn(chunkManager).when(dimension).getChunkManager();
        when(chunkManager.getChunkByDimensionPos(1, 3)).thenReturn(chunk);
        when(chunk.getBlockState(1, 2, 3, 0)).thenReturn(STONE.getDefaultState());

        var eventCount = new AtomicInteger();
        Consumer<BlockPlaceEvent> listener = event -> eventCount.incrementAndGet();
        var eventBus = Server.getInstance().getEventBus();
        eventBus.registerListenerFor(BlockPlaceEvent.class, listener);
        try {
            assertTrue(dimension.setBlockState(1, 2, 3, AIR.getDefaultState(), 0, false, false, false, null));
        } finally {
            eventBus.unregisterListenerFor(BlockPlaceEvent.class, listener);
        }

        assertEquals(0, eventCount.get());
        verify(chunk).setBlockState(1, 2, 3, AIR.getDefaultState(), 0, false);
    }

    /**
     * Submits a non-air replacement and confirms listeners still control it.
     * Player context remains optional for writes initiated by server systems.
     */
    @Test
    void nonAirReplacementStillDispatchesCancellableBlockPlaceEvent() {
        var chunkManager = mock(AllayChunkManager.class);
        var chunk = mock(Chunk.class);
        var dimension = mock(AllayDimension.class, CALLS_REAL_METHODS);
        doReturn(chunkManager).when(dimension).getChunkManager();
        when(chunkManager.getChunkByDimensionPos(1, 3)).thenReturn(chunk);
        when(chunk.getBlockState(1, 2, 3, 0)).thenReturn(STONE.getDefaultState());

        var capturedEvent = new AtomicReference<BlockPlaceEvent>();
        Consumer<BlockPlaceEvent> listener = event -> {
            capturedEvent.set(event);
            event.cancel();
        };
        var eventBus = Server.getInstance().getEventBus();
        eventBus.registerListenerFor(BlockPlaceEvent.class, listener);
        try {
            assertFalse(dimension.setBlockState(1, 2, 3, DIRT.getDefaultState(), 0, false, false, false, null));
        } finally {
            eventBus.unregisterListenerFor(BlockPlaceEvent.class, listener);
        }

        assertNull(capturedEvent.get().getInteractInfo());
        verify(chunk, never()).setBlockState(anyInt(), anyInt(), anyInt(), any(), anyInt(), anyBoolean());
    }
}
