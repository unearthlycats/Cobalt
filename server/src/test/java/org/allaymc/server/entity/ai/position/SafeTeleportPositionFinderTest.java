package org.allaymc.server.entity.ai.position;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockType;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code SafeTeleportPositionFinderTest} verifies that candidate locations require both collidable support and an
 * affirmative full-body physics safety check before callers receive a teleport destination.
 */
class SafeTeleportPositionFinderTest {

    /**
     * Returns a supported destination only when the entity's collision-aware standing query accepts it.
     */
    @Test
    void returnsOnlyPhysicsValidatedPosition() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        var support = mock(BlockState.class);
        var supportData = mock(BlockStateData.class);
        var blockType = mock(BlockType.class);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getBaseAABB()).thenReturn(new AABBd(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(support);
        when(support.getBlockStateData()).thenReturn(supportData);
        when(supportData.hasCollision()).thenReturn(true);
        when(support.getBlockType()).thenReturn(blockType);
        when(blockType.hasBlockTag(BlockTags.WATER)).thenReturn(false);
        when(blockType.hasBlockTag(BlockTags.LAVA)).thenReturn(false);
        when(entity.canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(dimension))).thenReturn(true);

        var destination = SafeTeleportPositionFinder.findNearby(
                entity,
                new Location3d(0, 64, 0, dimension),
                2,
                4,
                new Random(4)
        );

        assertNotNull(destination);
    }

    /**
     * Leaves the entity in place when every candidate fails the collision-aware standing query.
     */
    @Test
    void rejectsEveryUnsafeCandidate() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        var support = mock(BlockState.class);
        var supportData = mock(BlockStateData.class);
        var blockType = mock(BlockType.class);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getBaseAABB()).thenReturn(new AABBd(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(support);
        when(support.getBlockStateData()).thenReturn(supportData);
        when(supportData.hasCollision()).thenReturn(true);
        when(support.getBlockType()).thenReturn(blockType);
        when(blockType.hasBlockTag(BlockTags.WATER)).thenReturn(false);
        when(blockType.hasBlockTag(BlockTags.LAVA)).thenReturn(false);
        when(entity.canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(dimension))).thenReturn(false);

        var destination = SafeTeleportPositionFinder.findNearby(
                entity,
                new Location3d(0, 64, 0, dimension),
                2,
                4,
                new Random(7)
        );

        assertNull(destination);
    }
}
