package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code EntityPerceptionTest} protects eye-to-eye visibility from solid
 * blocks and confirms that open sight lines remain eligible.
 */
class EntityPerceptionTest {

    /**
     * Samples an unobstructed line with a dimension that reports no collision.
     * The test verifies that open space does not classify a distant target as
     * hidden.
     */
    @Test
    void openLineOfSightShouldReturnTrue() {
        var dimension = mock(Dimension.class);
        var state = mock(BlockState.class);
        var data = mock(BlockStateData.class);
        when(state.getBlockStateData()).thenReturn(data);
        when(data.hasCollision()).thenReturn(false);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(state);

        var observer = mock(Entity.class);
        var target = mock(Entity.class);
        when(observer.getDimension()).thenReturn(dimension);
        when(observer.getLocation()).thenReturn(new Location3d(0.5, 1, 0.5, dimension));
        when(target.getLocation()).thenReturn(new Location3d(3.5, 1, 0.5, dimension));
        when(observer.getEyeHeight()).thenReturn(1.62);
        when(target.getEyeHeight()).thenReturn(1.62);

        assertTrue(EntityPerception.hasLineOfSight(observer, target));
    }

    /**
     * Places collidable geometry on the ray between both eye positions. The
     * test verifies that a target remains hidden until the obstacle is removed.
     */
    @Test
    void blockedLineOfSightShouldReturnFalse() {
        var dimension = mock(Dimension.class);
        var openState = mock(BlockState.class);
        var openData = mock(BlockStateData.class);
        when(openState.getBlockStateData()).thenReturn(openData);
        when(openData.hasCollision()).thenReturn(false);

        var solidState = mock(BlockState.class);
        var solidData = mock(BlockStateData.class);
        when(solidState.getBlockStateData()).thenReturn(solidData);
        when(solidData.hasCollision()).thenReturn(true);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(openState);
        when(dimension.getBlockState(2, 2, 0)).thenReturn(solidState);

        var observer = mock(Entity.class);
        var target = mock(Entity.class);
        when(observer.getDimension()).thenReturn(dimension);
        when(observer.getLocation()).thenReturn(new Location3d(0.5, 1, 0.5, dimension));
        when(target.getLocation()).thenReturn(new Location3d(4.5, 1, 0.5, dimension));
        when(observer.getEyeHeight()).thenReturn(1.62);
        when(target.getEyeHeight()).thenReturn(1.62);

        assertFalse(EntityPerception.hasLineOfSight(observer, target));
    }
}
