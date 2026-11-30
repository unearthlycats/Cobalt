package org.allaymc.server.block.component;

import org.allaymc.api.block.dto.Block;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.position.Position3i;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.allaymc.testutils.AllayTestExtension;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;

/**
 * {@code SnowGolemCreationHelperTest} verifies that only a complete two-block
 * snow structure with a carved or lit pumpkin creates a single Snow Golem.
 * It protects block-position validation and prevents invalid arrangements from
 * spawning or removing blocks.
 */
@ExtendWith(AllayTestExtension.class)
class SnowGolemCreationHelperTest {

    /**
     * Replaces a complete vertical structure with a Snow Golem and verifies
     * every structure block is removed exactly once.
     */
    @Test
    void completeStructureCreatesOneSnowGolem() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var oldBlock = mock(Block.class);
        var head = mock(BlockState.class);
        var upper = mock(BlockState.class);
        var lower = mock(BlockState.class);
        when(oldBlock.getDimension()).thenReturn(dimension);
        when(oldBlock.getPosition()).thenReturn(new Position3i(0, 10, 0, dimension));
        when(dimension.getEntityManager()).thenReturn(manager);
        when(dimension.getBlockState(0, 10, 0)).thenReturn(head);
        when(dimension.getBlockState(0, 9, 0)).thenReturn(upper);
        when(dimension.getBlockState(0, 8, 0)).thenReturn(lower);
        doReturn(BlockTypes.CARVED_PUMPKIN).when(head).getBlockType();
        doReturn(BlockTypes.SNOW).when(upper).getBlockType();
        doReturn(BlockTypes.SNOW).when(lower).getBlockType();
        when(dimension.setBlockState(
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any(BlockState.class)
        )).thenReturn(true);

        SnowGolemCreationHelper.tryCreate(oldBlock);

        verify(dimension).setBlockState(0, 10, 0, BlockTypes.AIR.getDefaultState());
        verify(dimension).setBlockState(0, 9, 0, BlockTypes.AIR.getDefaultState());
        verify(dimension).setBlockState(0, 8, 0, BlockTypes.AIR.getDefaultState());
        verify(manager).addEntity(org.mockito.ArgumentMatchers.isA(Entity.class));
    }

    /**
     * Rejects an invalid arrangement and must not remove blocks or add an entity.
     */
    @Test
    void invalidStructureDoesNotSpawn() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var oldBlock = mock(Block.class);
        var head = mock(BlockState.class);
        var upper = mock(BlockState.class);
        var lower = mock(BlockState.class);
        when(oldBlock.getDimension()).thenReturn(dimension);
        when(oldBlock.getPosition()).thenReturn(new Position3i(0, 10, 0, dimension));
        when(dimension.getEntityManager()).thenReturn(manager);
        when(dimension.getBlockState(0, 10, 0)).thenReturn(head);
        when(dimension.getBlockState(0, 9, 0)).thenReturn(upper);
        when(dimension.getBlockState(0, 8, 0)).thenReturn(lower);
        doReturn(BlockTypes.CARVED_PUMPKIN).when(head).getBlockType();
        doReturn(BlockTypes.SNOW).when(upper).getBlockType();
        doReturn(BlockTypes.DIRT).when(lower).getBlockType();

        SnowGolemCreationHelper.tryCreate(oldBlock);

        verify(dimension, never()).setBlockState(
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any(BlockState.class)
        );
        verify(manager, never()).addEntity(org.mockito.ArgumentMatchers.any(Entity.class));
    }
}
