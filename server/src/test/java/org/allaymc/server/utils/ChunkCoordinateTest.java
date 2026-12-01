package org.allaymc.server.utils;

import org.allaymc.api.math.MathUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code ChunkCoordinateTest} verifies block-to-chunk conversion at positive
 * and negative boundaries. The chunk selection must match flooring used by
 * block lookup, especially for fractional positions just below zero or a
 * negative multiple of sixteen.
 */
class ChunkCoordinateTest {

    /**
     * Checks exact boundaries and negative fractional positions. Values just
     * below a negative chunk boundary must remain in the chunk on its negative
     * side rather than being truncated toward zero.
     */
    @Test
    void floorsBlockCoordinatesBeforeSelectingChunks() {
        assertEquals(0, MathUtils.blockToChunk(15.999));
        assertEquals(1, MathUtils.blockToChunk(16));
        assertEquals(-1, MathUtils.blockToChunk(-0.001));
        assertEquals(-1, MathUtils.blockToChunk(-16));
        assertEquals(-2, MathUtils.blockToChunk(-16.001));
        assertEquals(-2, MathUtils.blockToChunk(-32));
    }
}
