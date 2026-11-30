package org.allaymc.server.block.component;

import org.allaymc.api.block.dto.Block;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.position.Position3i;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code IronGolemCreationHelperTest} verifies both horizontal T orientations and rejects incomplete structures.
 * It checks block consumption and entity type so registration alone cannot satisfy the construction regression.
 */
@ExtendWith(AllayTestExtension.class)
class IronGolemCreationHelperTest {

    /**
     * Completes the iron-block T with either horizontal arm orientation. Each valid pattern must consume its five
     * blocks and enqueue exactly one registered Iron Golem.
     */
    @ParameterizedTest
    @CsvSource({"1, 0", "0, 1"})
    void createsIronGolemForBothArmOrientations(int armX, int armZ) {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var placement = mock(Block.class);
        var head = mock(BlockState.class);
        var center = mock(BlockState.class);
        var base = mock(BlockState.class);
        var firstArm = mock(BlockState.class);
        var secondArm = mock(BlockState.class);
        when(placement.getDimension()).thenReturn(dimension);
        when(placement.getPosition()).thenReturn(new Position3i(0, 10, 0, dimension));
        when(dimension.getEntityManager()).thenReturn(manager);
        when(dimension.getBlockState(0, 10, 0)).thenReturn(head);
        when(dimension.getBlockState(0, 9, 0)).thenReturn(center);
        when(dimension.getBlockState(0, 8, 0)).thenReturn(base);
        when(dimension.getBlockState(-armX, 9, -armZ)).thenReturn(firstArm);
        when(dimension.getBlockState(armX, 9, armZ)).thenReturn(secondArm);
        doReturn(BlockTypes.CARVED_PUMPKIN).when(head).getBlockType();
        doReturn(BlockTypes.IRON_BLOCK).when(center).getBlockType();
        doReturn(BlockTypes.IRON_BLOCK).when(base).getBlockType();
        doReturn(BlockTypes.IRON_BLOCK).when(firstArm).getBlockType();
        doReturn(BlockTypes.IRON_BLOCK).when(secondArm).getBlockType();
        when(dimension.setBlockState(anyInt(), anyInt(), anyInt(), any())).thenReturn(true);

        IronGolemCreationHelper.tryCreate(placement);

        verify(dimension).setBlockState(0, 10, 0, BlockTypes.AIR.getDefaultState());
        verify(dimension).setBlockState(0, 9, 0, BlockTypes.AIR.getDefaultState());
        verify(dimension).setBlockState(0, 8, 0, BlockTypes.AIR.getDefaultState());
        verify(dimension).setBlockState(-armX, 9, -armZ, BlockTypes.AIR.getDefaultState());
        verify(dimension).setBlockState(armX, 9, armZ, BlockTypes.AIR.getDefaultState());
        var golem = ArgumentCaptor.forClass(Entity.class);
        verify(manager).addEntity(golem.capture());
        assertSame(EntityTypes.IRON_GOLEM, golem.getValue().getEntityType());
    }

    /**
     * Leaves an incomplete iron T untouched and queues no entity. This guards the failure path where a pumpkin is
     * placed above a vertical column but one or both horizontal arms are missing.
     */
    @Test
    void incompleteStructureDoesNotConsumeBlocks() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var placement = mock(Block.class);
        var head = mock(BlockState.class);
        var center = mock(BlockState.class);
        var base = mock(BlockState.class);
        when(placement.getDimension()).thenReturn(dimension);
        when(placement.getPosition()).thenReturn(new Position3i(0, 10, 0, dimension));
        when(dimension.getEntityManager()).thenReturn(manager);
        when(dimension.getBlockState(0, 10, 0)).thenReturn(head);
        when(dimension.getBlockState(0, 9, 0)).thenReturn(center);
        when(dimension.getBlockState(0, 8, 0)).thenReturn(base);
        doReturn(BlockTypes.CARVED_PUMPKIN).when(head).getBlockType();
        doReturn(BlockTypes.IRON_BLOCK).when(center).getBlockType();
        doReturn(BlockTypes.IRON_BLOCK).when(base).getBlockType();

        IronGolemCreationHelper.tryCreate(placement);

        verify(dimension, never()).setBlockState(anyInt(), anyInt(), anyInt(), any());
        verify(manager, never()).addEntity(any(Entity.class));
    }
}
