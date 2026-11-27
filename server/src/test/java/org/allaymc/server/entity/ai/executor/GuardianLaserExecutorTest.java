package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.eq;

/**
 * {@code GuardianLaserExecutorTest} verifies charged, ranged aquatic combat
 * without requiring a live water world. The tests protect charge duration,
 * target-loss cleanup, and cooldown state transitions.
 */
class GuardianLaserExecutorTest {

    /**
     * Keeps charging until forty valid executions then applies one living-
     * entity damage container and enters cooldown. No damage can occur before
     * the charge threshold is reached.
     */
    @Test
    void chargesBeforeApplyingOneHit() {
        var fixture = new Fixture(4, GameMode.SURVIVAL);
        var executor = new GuardianLaserExecutor(14, 6);
        executor.onStart(fixture.guardian);

        for (int tick = 0; tick < 39; tick++) {
            assertTrue(executor.execute(fixture.guardian));
        }
        verify(fixture.target, org.mockito.Mockito.never()).attack(any(DamageContainer.class));

        assertTrue(executor.execute(fixture.guardian));

        verify(fixture.target).attack(any(DamageContainer.class));
        verify(fixture.memory).put(MemoryTypes.GUARDIAN_ATTACK_COOLDOWN, 20);
    }

    /**
     * Stops charging when the sensed target leaves valid combat mode.
     * Creative players must not preserve a route or charged laser state.
     */
    @Test
    void creativeTargetClearsCombatState() {
        var fixture = new Fixture(4, GameMode.CREATIVE);
        var executor = new GuardianLaserExecutor(14, 6);
        executor.onStart(fixture.guardian);

        assertFalse(executor.execute(fixture.guardian));
        verify(fixture.memory).put(MemoryTypes.GUARDIAN_ATTACK_TICKS, 0);
    }

    /**
     * Supplies one isolated Guardian, one player target, and shared memory.
     */
    private static class Fixture {
        private final Dimension dimension = mock(Dimension.class);
        private final MemoryStorage memory = mock(MemoryStorage.class);
        private final EntityIntelligent guardian = mock(EntityIntelligent.class);
        private final EntityPlayer target = mock(EntityPlayer.class);
        private final EntityManager manager = mock(EntityManager.class);
        private int attackTicks;
        private int attackCooldown;

        /**
         * Creates a target fixture at four blocks with the requested game mode.
         */
        private Fixture(double targetX, GameMode gameMode) {
            when(guardian.getDimension()).thenReturn(dimension);
            when(guardian.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
            when(guardian.getMemoryStorage()).thenReturn(memory);
            when(guardian.getBehaviorGroup()).thenReturn(mock(BehaviorGroup.class));
            when(guardian.getLookTarget()).thenReturn(null);
            when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(42L);
            when(memory.get(MemoryTypes.GUARDIAN_ATTACK_COOLDOWN)).thenAnswer(invocation -> attackCooldown);
            when(memory.get(MemoryTypes.GUARDIAN_ATTACK_TICKS)).thenAnswer(invocation -> attackTicks);
            doAnswer(invocation -> {
                attackTicks = invocation.getArgument(1);
                return null;
            }).when(memory).put(eq(MemoryTypes.GUARDIAN_ATTACK_TICKS), org.mockito.ArgumentMatchers.anyInt());
            doAnswer(invocation -> {
                attackCooldown = invocation.getArgument(1);
                return null;
            }).when(memory).put(eq(MemoryTypes.GUARDIAN_ATTACK_COOLDOWN), org.mockito.ArgumentMatchers.anyInt());
            when(dimension.getEntityManager()).thenReturn(manager);
            when(manager.getEntity(42L)).thenReturn(target);
            when(target.getDimension()).thenReturn(dimension);
            when(target.isDead()).thenReturn(false);
            when(target.getGameMode()).thenReturn(gameMode);
            when(target.getLocation()).thenReturn(new Location3d(targetX, 64, 0, dimension));
            when(target.getEyeHeight()).thenReturn(1.62);
            when(target.attack(any(DamageContainer.class))).thenReturn(true);
        }
    }
}
