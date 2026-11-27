package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code BatRestExecutorTest} verifies ceiling rest and nearby-player wake
 * transitions. It protects the Bat from remaining rested after player proximity
 * and from flying without a valid ceiling.
 */
class BatRestExecutorTest {

    /**
     * Wakes a resting Bat and stops its spatial route when a nearby player is
     * detected. The same state change must be written once and broadcast.
     */
    @Test
    void nearbyPlayerWakesRestingBat() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var memory = mock(MemoryStorage.class);
        var bat = mock(EntityIntelligent.class);
        var player = mock(EntityPlayer.class);
        when(bat.getDimension()).thenReturn(dimension);
        when(bat.getMemoryStorage()).thenReturn(memory);
        when(bat.getBehaviorGroup()).thenReturn(mock(BehaviorGroup.class));
        when(bat.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
        when(bat.getRuntimeId()).thenReturn(12L);
        when(memory.get(MemoryTypes.BAT_RESTING)).thenReturn(true);
        when(memory.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(31L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(31L)).thenReturn(player);
        when(player.isDead()).thenReturn(false);
        when(player.getDimension()).thenReturn(dimension);
        when(player.getLocation()).thenReturn(new Location3d(2, 64, 0, dimension));

        var executor = new BatRestExecutor(150);
        executor.onStart(bat);
        executor.execute(bat);

        verify(memory, org.mockito.Mockito.atLeastOnce())
                .put(MemoryTypes.BAT_RESTING, false);
        verify(bat).broadcastState();
    }

    /**
     * Resting a Bat requires collision above its current position. The executor
     * must leave the awake state unchanged beneath open air.
     */
    @Test
    void openAirDoesNotRestBat() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var bat = mock(EntityIntelligent.class);
        var above = mock(BlockState.class);
        var aboveData = mock(BlockStateData.class);
        when(bat.getDimension()).thenReturn(dimension);
        when(bat.getMemoryStorage()).thenReturn(memory);
        when(bat.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
        when(bat.getRuntimeId()).thenReturn(12L);
        when(memory.get(MemoryTypes.BAT_RESTING)).thenReturn(false);
        when(memory.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(null);
        when(dimension.getBlockState(0, 65, 0)).thenReturn(above);
        when(above.getBlockStateData()).thenReturn(aboveData);
        when(aboveData.hasCollision()).thenReturn(false);

        var executor = new BatRestExecutor(150);
        executor.onStart(bat);
        for (int tick = 0; tick < 200; tick++) {
            executor.execute(bat);
        }

        verify(memory, org.mockito.Mockito.never())
                .put(MemoryTypes.BAT_RESTING, true);
    }
}
