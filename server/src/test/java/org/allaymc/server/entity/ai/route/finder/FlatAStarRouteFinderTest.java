package org.allaymc.server.entity.ai.route.finder;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.ai.route.posevaluator.WalkingPosEvaluator;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code FlatAStarRouteFinderTest} verifies waypoint heights for water and solid ground.
 */
@ExtendWith(AllayTestExtension.class)
class FlatAStarRouteFinderTest {

    /**
     * Keeps water-entry waypoints inside fluid while preserving collision-top heights for ordinary ground.
     * The regression prevents the walking controller from interpreting a water surface as a one-block obstacle.
     */
    @Test
    void waterSupportDoesNotAddAnEntryStep() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.WATER.getDefaultState());
        var routeFinder = new FlatAStarRouteFinder(new WalkingPosEvaluator());

        assertEquals(63, routeFinder.computeStandingY(0, 64, 0, dimension));

        when(dimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.STONE.getDefaultState());
        assertEquals(64, routeFinder.computeStandingY(0, 64, 0, dimension));
    }
}
