package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code MeleeAttackExecutorRouteTargetTest} protects stable pursuit goals
 * while a target moves slightly or a different target is selected.
 */
class MeleeAttackExecutorRouteTargetTest {

    /**
     * Verifies ordinary target movement retains the route destination until
     * its saved goal is meaningfully stale, then requests one route refresh.
     */
    @Test
    void routeTargetChangesOnlyAfterMeaningfulDisplacement() {
        var entity = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var memoryStorage = mock(MemoryStorage.class);
        when(entity.getMemoryStorage()).thenReturn(memoryStorage);
        when(memoryStorage.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(7L);
        when(entity.getDimension()).thenReturn(dimension);
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(entityManager.getEntity(7L)).thenReturn(target);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(target.isAlive()).thenReturn(true);
        when(target.getEyeHeight()).thenReturn(1.6);
        when(target.getLocation()).thenReturn(
                new Location3d(3.2, 64, 0.5, null),
                new Location3d(3.8, 64, 0.5, null),
                new Location3d(6.2, 64, 0.5, null),
                new Location3d(7.3, 64, 0.5, null)
        );

        var executor = new MeleeAttackExecutor(MemoryTypes.NEAREST_PLAYER, 0.1f, 40, 30);
        executor.onStart(entity);
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));

        ArgumentCaptor<Vector3dc> targetCaptor = ArgumentCaptor.forClass(Vector3dc.class);
        verify(entity, times(2)).setMoveTarget(targetCaptor.capture());
        var publishedTargets = targetCaptor.getAllValues();
        assertNotSame(publishedTargets.get(0), publishedTargets.get(1));
        assertEquals(3.2, publishedTargets.get(0).x(), 0.0001);
        assertEquals(7.3, publishedTargets.get(1).x(), 0.0001);
        verify(behaviorGroup, times(2)).setRouteUpdateRequired(true);
    }

    /**
     * Forces a fresh route when target memory selects a different entity at the same coordinates.
     * Equal positions do not make two target identities interchangeable for an active pursuit.
     */
    @Test
    void routeTargetChangesWhenTargetIdentityChanges() {
        var entity = mock(EntityIntelligent.class);
        var firstTarget = mock(EntityLiving.class);
        var secondTarget = mock(EntityLiving.class);
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var memoryStorage = mock(MemoryStorage.class);
        var sameTargetLocation = new Location3d(3.2, 64, 0.5, null);
        when(entity.getMemoryStorage()).thenReturn(memoryStorage);
        when(memoryStorage.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(7L, 8L);
        when(entity.getDimension()).thenReturn(dimension);
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(entityManager.getEntity(7L)).thenReturn(firstTarget);
        when(entityManager.getEntity(8L)).thenReturn(secondTarget);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(firstTarget.isAlive()).thenReturn(true);
        when(secondTarget.isAlive()).thenReturn(true);
        when(firstTarget.getEyeHeight()).thenReturn(1.6);
        when(secondTarget.getEyeHeight()).thenReturn(1.6);
        when(firstTarget.getLocation()).thenReturn(sameTargetLocation);
        when(secondTarget.getLocation()).thenReturn(sameTargetLocation);

        var executor = new MeleeAttackExecutor(MemoryTypes.NEAREST_PLAYER, 0.1f, 40, 30);
        executor.onStart(entity);
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));

        verify(entity, times(2)).setMoveTarget(any());
        verify(behaviorGroup, times(2)).setRouteUpdateRequired(true);
    }

    /**
     * Refreshes the route when the entity reaches its saved destination but the moving target remains outside attack range.
     * This prevents a stable goal from becoming a stale endpoint after the chaser catches up to the old position.
     */
    @Test
    void routeTargetRefreshesAfterReachingOldGoal() {
        var entity = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var memoryStorage = mock(MemoryStorage.class);
        when(entity.getMemoryStorage()).thenReturn(memoryStorage);
        when(memoryStorage.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(7L);
        when(entity.getDimension()).thenReturn(dimension);
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(entityManager.getEntity(7L)).thenReturn(target);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getLocation()).thenReturn(
                new Location3d(0.5, 64, 0.5, null),
                new Location3d(3.2, 64, 0.5, null)
        );
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(target.isAlive()).thenReturn(true);
        when(target.getEyeHeight()).thenReturn(1.6);
        when(target.getLocation()).thenReturn(
                new Location3d(3.2, 64, 0.5, null),
                new Location3d(5.0, 64, 0.5, null)
        );

        var executor = new MeleeAttackExecutor(MemoryTypes.NEAREST_PLAYER, 0.1f, 40, 30);
        executor.onStart(entity);
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));

        verify(entity, times(2)).setMoveTarget(any());
        verify(behaviorGroup, times(2)).setRouteUpdateRequired(true);
    }

    /**
     * Resolves the dedicated Villager memory and applies melee damage after the configured cooldown.
     * This confirms Villager pursuit can share the existing executor without overwriting player-retaliation memory.
     */
    @Test
    void villagerMemoryDrivesMeleeAttack() {
        var entity = mock(EntityIntelligent.class);
        var villager = mock(EntityLiving.class);
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var memoryStorage = mock(MemoryStorage.class);
        when(entity.getMemoryStorage()).thenReturn(memoryStorage);
        when(memoryStorage.get(MemoryTypes.NEAREST_VILLAGER)).thenReturn(7L);
        when(entity.getDimension()).thenReturn(dimension);
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(entityManager.getEntity(7L)).thenReturn(villager);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(villager.isAlive()).thenReturn(true);
        when(villager.getEyeHeight()).thenReturn(1.6);
        when(villager.getLocation()).thenReturn(new Location3d(1.5, 64, 0.5, dimension));
        when(villager.attack(any())).thenReturn(true);

        var executor = new MeleeAttackExecutor(
                MemoryTypes.NEAREST_VILLAGER, 0.1f, 40, true, 30, Math.sqrt(2.5), false
        ) {
            @Override
            protected float getAttackDamage(EntityIntelligent attacker, EntityLiving target) {
                return 3.0f;
            }
        };
        executor.onStart(entity);
        for (int tick = 0; tick <= 30; tick++) {
            assertTrue(executor.execute(entity));
        }

        verify(villager).attack(any());
    }
}
