package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.server.entity.ai.memory.MemoryStorageImpl;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code IronGolemMeleeAttackExecutorTest} verifies the windup, one-hit strike, vertical impulse, and persistent
 * cooldown. It protects the golem-specific attack lifecycle without relying on a live client animation.
 */
class IronGolemMeleeAttackExecutorTest {

    /**
     * Holds the raised-arm memory through the windup, then applies one attack with vertical knockback and records
     * recovery. Repeated in-range ticks must not bypass the entity-tick cooldown.
     */
    @Test
    void windsUpLaunchesTargetAndWaitsForCooldown() {
        var golem = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = new MemoryStorageImpl();
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(golem.getMemoryStorage()).thenReturn(memory);
        when(golem.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(golem.getDimension()).thenReturn(dimension);
        when(golem.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(golem.getTick()).thenReturn(100L);
        when(target.isAlive()).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));
        when(target.getEyeHeight()).thenReturn(1.6);
        when(target.attack(any())).thenReturn(true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(42L)).thenReturn(target);
        memory.put(MemoryTypes.ATTACK_TARGET, 42L);

        var executor = new IronGolemMeleeAttackExecutor() {
            @Override
            protected float getAttackDamage(EntityIntelligent entity, EntityLiving victim) {
                return 15.0f;
            }
        };
        executor.onStart(golem);

        for (int tick = 0; tick < 9; tick++) {
            assertTrue(executor.execute(golem));
            assertTrue(memory.get(MemoryTypes.IRON_GOLEM_ATTACKING));
        }
        assertEquals(0L, memory.get(MemoryTypes.IRON_GOLEM_ATTACK_COOLDOWN_UNTIL));

        assertTrue(executor.execute(golem));
        var damage = org.mockito.ArgumentCaptor.forClass(DamageContainer.class);
        verify(target).attack(damage.capture());
        assertEquals(15.0f, damage.getValue().getFinalDamage());
        assertEquals(0.35, damage.getValue().getKnockback(), 0.0001);
        assertEquals(0.8, damage.getValue().getKnockbackVertical(), 0.0001);
        assertFalse(memory.get(MemoryTypes.IRON_GOLEM_ATTACKING));
        assertEquals(130L, memory.get(MemoryTypes.IRON_GOLEM_ATTACK_COOLDOWN_UNTIL));

        for (int tick = 0; tick < 20; tick++) {
            executor.execute(golem);
        }
        verify(target, times(1)).attack(any());
    }

    /**
     * A target that exits attack range cancels the raised-arm windup and restores route pursuit. No stale preparation
     * metadata may remain after the golem returns to chasing.
     */
    @Test
    void leavingRangeCancelsWindup() {
        var golem = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = new MemoryStorageImpl();
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(golem.getMemoryStorage()).thenReturn(memory);
        when(golem.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(golem.getDimension()).thenReturn(dimension);
        when(golem.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(golem.getTick()).thenReturn(100L);
        when(golem.getMovementSpeed()).thenReturn(0.10f);
        when(golem.isPitchEnabled()).thenReturn(true);
        when(target.isAlive()).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(
                new Location3d(1, 0, 0, dimension),
                new Location3d(8, 0, 0, dimension)
        );
        when(target.getEyeHeight()).thenReturn(1.6);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(42L)).thenReturn(target);
        memory.put(MemoryTypes.ATTACK_TARGET, 42L);

        var executor = new IronGolemMeleeAttackExecutor();
        executor.onStart(golem);
        assertTrue(executor.execute(golem));
        assertTrue(memory.get(MemoryTypes.IRON_GOLEM_ATTACKING));

        assertTrue(executor.execute(golem));

        assertFalse(memory.get(MemoryTypes.IRON_GOLEM_ATTACKING));
        verify(golem).setMoveTarget(any(Vector3dc.class));
    }
}
