package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code CreeperFuseExecutorTest} verifies the close-range fuse transition and its retreat response without requiring
 * a live world or dispatching a completed explosion.
 */
class CreeperFuseExecutorTest {

    /**
     * Starts fuse progress and broadcasts the priming event only after a valid player enters the near-range threshold.
     */
    @Test
    void primesWhenValidPlayerIsClose() {
        var fixture = new Fixture(1, 0);
        var executor = new CreeperFuseExecutor();
        executor.onStart(fixture.creeper);

        assertTrue(executor.execute(fixture.creeper));

        verify(fixture.memory).put(MemoryTypes.CREEPER_FUSE_TICKS, 1);
        verify(fixture.memory).put(MemoryTypes.CREEPER_IGNITED, true);
        verify(fixture.creeper).applyAction(SimpleEntityAction.PRIME_CREEPER);
    }

    /**
     * Decreases swelling progress and reverses the client direction when the player leaves priming range but stays
     * inside the fuse-reset radius.
     */
    @Test
    void retreatsFuseWhenPlayerLeavesPrimeRange() {
        var fixture = new Fixture(2, 2);
        when(fixture.player.getLocation()).thenReturn(new Location3d(2, 0, 0, fixture.dimension));
        when(fixture.creeper.getBehaviorGroup()).thenReturn(mock(BehaviorGroup.class));
        var executor = new CreeperFuseExecutor();
        executor.onStart(fixture.creeper);

        assertTrue(executor.execute(fixture.creeper));

        verify(fixture.memory).put(MemoryTypes.CREEPER_FUSE_TICKS, 1);
        verify(fixture.memory).put(MemoryTypes.CREEPER_IGNITED, false);
        verify(fixture.creeper).broadcastState();
    }

    /**
     * Supplies isolated server contracts for one target and its current fuse memory.
     */
    private static class Fixture {
        private final Dimension dimension = mock(Dimension.class);
        private final MemoryStorage memory = mock(MemoryStorage.class);
        private final EntityIntelligent creeper = mock(EntityIntelligent.class);
        private final EntityPlayer player = mock(EntityPlayer.class);

        /**
         * Binds the mock Creeper to a survival player and the supplied fuse tick value.
         */
        private Fixture(double targetX, int fuseTicks) {
            var manager = mock(EntityManager.class);
            when(creeper.getDimension()).thenReturn(dimension);
            when(creeper.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
            when(creeper.getMemoryStorage()).thenReturn(memory);
            when(creeper.getLookTarget()).thenReturn(null);
            when(creeper.getBehaviorGroup()).thenReturn(mock(BehaviorGroup.class));
            when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(7L);
            when(memory.get(MemoryTypes.CREEPER_FUSE_TICKS)).thenReturn(fuseTicks);
            when(memory.get(MemoryTypes.CREEPER_IGNITED)).thenReturn(fuseTicks > 0);
            when(dimension.getEntityManager()).thenReturn(manager);
            when(manager.getEntity(7L)).thenReturn(player);
            when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
            when(player.isDead()).thenReturn(false);
            when(player.getDimension()).thenReturn(dimension);
            when(player.getLocation()).thenReturn(new Location3d(targetX, 0, 0, dimension));
            when(player.getEyeHeight()).thenReturn(1.6);
        }
    }
}
