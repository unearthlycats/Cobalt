package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockType;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.world.Dimension;
import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code EndermanDamageTeleportExecutorTest} verifies accepted-hit handling independently of tick timestamps.
 * The regression case ensures distinct damage records in one tick each receive a safe teleport attempt.
 * It protects the executor from collapsing multiple accepted hits into one timestamp-only action.
 */
class EndermanDamageTeleportExecutorTest {

    /**
     * Attempts a validated escape for two different damage records accepted during the same entity tick.
     * Reference identity must distinguish these hits because their public tick timestamps are equal.
     */
    @Test
    void teleportsOnceForEachDamageRecordInSameTick() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var entity = mock(EntityIntelligent.class);
        var support = mock(BlockState.class);
        var supportData = mock(BlockStateData.class);
        var blockType = mock(BlockType.class);
        var firstDamage = mock(DamageContainer.class);
        var secondDamage = mock(DamageContainer.class);
        var location = new Location3d(0, 64, 0, dimension);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(entity.getLocation()).thenReturn(location);
        when(entity.getBaseAABB()).thenReturn(new AABBd(-0.3, 0, -0.3, 0.3, 1.8, 0.3));
        when(entity.getRuntimeId()).thenReturn(91L);
        when(entity.isAlive()).thenReturn(true);
        when(entity.getLastDamage()).thenReturn(null);
        when(entity.getLastDamageTime()).thenReturn(100L);
        when(entity.canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(dimension))).thenReturn(true);
        when(entity.teleport(any(Location3dc.class))).thenReturn(true);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(support);
        when(support.getBlockStateData()).thenReturn(supportData);
        when(supportData.hasCollision()).thenReturn(true);
        when(support.getBlockType()).thenReturn(blockType);
        when(blockType.hasBlockTag(BlockTags.WATER)).thenReturn(false);
        when(blockType.hasBlockTag(BlockTags.LAVA)).thenReturn(false);

        var executor = new EndermanDamageTeleportExecutor();
        executor.onStart(entity);
        when(entity.getLastDamage()).thenReturn(firstDamage, secondDamage);

        executor.execute(entity);
        executor.execute(entity);

        verify(entity, times(2)).teleport(any(Location3dc.class));
    }
}
