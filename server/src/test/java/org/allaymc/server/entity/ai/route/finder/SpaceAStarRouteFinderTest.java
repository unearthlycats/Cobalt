package org.allaymc.server.entity.ai.route.finder;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.ai.route.posevaluator.SpacePosEvaluator;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code SpaceAStarRouteFinderTest} verifies that spatial candidates account
 * for the full entity box rather than only the waypoint's center block. The
 * tests protect obstacle clearance while retaining open-cell 3D navigation.
 */
@ExtendWith(AllayTestExtension.class)
class SpaceAStarRouteFinderTest {

    /**
     * Rejects a route cell when a neighboring solid block intersects only the
     * entity's outer width, despite the waypoint center remaining unobstructed.
     * This prevents wide flying and swimming entities from clipping through walls.
     */
    @Test
    void neighborCollisionRejectsAnOversizedEntityCandidate() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        when(entity.getAABB()).thenReturn(new AABBd(-0.6, 0, -0.6, 0.6, 1, 0.6));
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(-1, 0, 0)).thenReturn(BlockTypes.STONE.getDefaultState());

        assertFalse(new SpaceAStarRouteFinder(alwaysSuitable())
                .isSpacePassable(0, 0, 0, dimension, entity));
    }

    /**
     * Accepts an unobstructed candidate when every block overlapped by the
     * entity is known and clear. The evaluator remains responsible for domain rules.
     */
    @Test
    void clearEntityVolumeRemainsNavigable() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        when(entity.getAABB()).thenReturn(new AABBd(-0.3, 0, -0.3, 0.3, 0.8, 0.3));
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());

        assertTrue(new SpaceAStarRouteFinder(alwaysSuitable())
                .isSpacePassable(0, 0, 0, dimension, entity));
    }

    /**
     * Supplies an evaluator that accepts every clear candidate for collision-focused cases.
     */
    private static SpacePosEvaluator alwaysSuitable() {
        return (entity, position) -> true;
    }
}
