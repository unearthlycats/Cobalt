package org.allaymc.server.entity.ai.route.posevaluator;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockType;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.world.Dimension;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code SpatialPosEvaluatorTest} protects aquatic and aerial route domains
 * from accepting incompatible fluid cells. It verifies water-only aquatic
 * candidates and lava exclusion for both spatial domains.
 */
class SpatialPosEvaluatorTest {

    /**
     * Accepts a water candidate for aquatic routing and rejects the same position
     * when its block represents lava.
     */
    @Test
    void aquaticCandidatesRequireWater() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        var waterState = mock(BlockState.class);
        var lavaState = mock(BlockState.class);
        var waterType = mock(BlockType.class);
        var lavaType = mock(BlockType.class);
        when(entity.getDimension()).thenReturn(dimension);
        when(waterState.getBlockType()).thenReturn(waterType);
        when(lavaState.getBlockType()).thenReturn(lavaType);
        when(waterType.hasBlockTag(BlockTags.WATER)).thenReturn(true);
        when(waterType.hasBlockTag(BlockTags.LAVA)).thenReturn(false);
        when(lavaType.hasBlockTag(BlockTags.WATER)).thenReturn(false);
        when(lavaType.hasBlockTag(BlockTags.LAVA)).thenReturn(true);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(waterState);

        var evaluator = new AquaticPosEvaluator();
        assertTrue(evaluator.evaluate(entity, new Vector3d(1.5, 2.5, 3.5)));

        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(lavaState);
        assertFalse(evaluator.evaluate(entity, new Vector3d(1.5, 2.5, 3.5)));
    }

    /**
     * Rejects lava for aerial routing while allowing an ordinary open block.
     * The open block's missing collision state is handled by the space finder,
     * while the evaluator supplies only fluid-domain restrictions.
     */
    @Test
    void aerialCandidatesRejectLava() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        var openState = mock(BlockState.class);
        var lavaState = mock(BlockState.class);
        var openType = mock(BlockType.class);
        var lavaType = mock(BlockType.class);
        when(entity.getDimension()).thenReturn(dimension);
        when(openState.getBlockType()).thenReturn(openType);
        when(lavaState.getBlockType()).thenReturn(lavaType);
        when(openType.hasBlockTag(BlockTags.LAVA)).thenReturn(false);
        when(lavaType.hasBlockTag(BlockTags.LAVA)).thenReturn(true);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(openState);

        var evaluator = new AerialPosEvaluator();
        assertTrue(evaluator.evaluate(entity, new Vector3d(1.5, 2.5, 3.5)));
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(lavaState);
        assertFalse(evaluator.evaluate(entity, new Vector3d(1.5, 2.5, 3.5)));
    }
}
