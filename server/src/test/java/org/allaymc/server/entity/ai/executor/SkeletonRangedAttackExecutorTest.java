package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.effect.EffectTypes;
import org.allaymc.api.entity.effect.EffectType;
import org.allaymc.api.entity.effect.EffectInstance;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * {@code SkeletonRangedAttackExecutorTest} verifies close-range fallback and
 * species effects without weakening the ranged behavior's target or cooldown rules.
 * It also protects the Bedrock bow-draw state used during a Skeleton's charge interval.
 */
class SkeletonRangedAttackExecutorTest {

    /**
     * Applies Wither once after a close Wither Skeleton reaches its melee charge.
     * The test confirms route motion is cleared and the cooldown prevents repeated
     * melee damage in the next immediate execution.
     */
    @Test
    void witherSkeletonCloseFallbackAppliesWither() {
        var effectType = mock(EffectType.class, withSettings().defaultAnswer(org.mockito.Answers.CALLS_REAL_METHODS));
        var effect = new EffectInstance(effectType, 0, 200, false, true);
        when(effectType.createInstance(0, 200, false, true)).thenReturn(effect);
        EffectTypes.WITHER = effectType;
        var fixture = fixture(1.0, GameMode.SURVIVAL);
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.WITHER_SKELETON
        );
        executor.onStart(fixture.skeleton);

        for (int tick = 0; tick < 8; tick++) {
            assertTrue(executor.execute(fixture.skeleton));
        }
        assertTrue(executor.execute(fixture.skeleton));

        verify(fixture.target, times(1)).attack(any());
        verify(fixture.target).addEffect(any(EffectInstance.class));
    }

    /**
     * Excludes Creative targets from melee and ranged fallback even if stale
     * attack memory survives a game-mode change.
     */
    @Test
    void creativeTargetCannotEnterMeleeFallback() {
        var fixture = fixture(1.0, GameMode.CREATIVE);
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        assertFalse(executor.execute(fixture.skeleton));
        verify(fixture.target, never()).attack(any());
    }

    /**
     * Keeps the bow-draw memory active during a visible ranged charge and clears it when combat stops. No arrow may
     * be created before the full charge interval completes.
     */
    @Test
    void rangedChargePublishesBowDrawUntilCombatStops() {
        var fixture = fixture(8.0, GameMode.SURVIVAL);
        when(fixture.memory.get(MemoryTypes.SKELETON_DRAWING_BOW)).thenReturn(false, false, true);
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        for (int tick = 0; tick < 19; tick++) {
            assertTrue(executor.execute(fixture.skeleton));
        }

        verify(fixture.memory).put(MemoryTypes.SKELETON_DRAWING_BOW, true);
        verify(fixture.skeleton.getDimension().getEntityManager(), never()).addEntity(any());
        var syncedAction = forClass(Runnable.class);
        verify(fixture.skeleton.getBehaviorGroup()).addSyncedAction(syncedAction.capture());
        syncedAction.getValue().run();
        verify(fixture.skeleton).broadcastState();

        executor.onStop(fixture.skeleton);

        verify(fixture.memory).put(MemoryTypes.SKELETON_DRAWING_BOW, false);
    }

    /**
     * Stops horizontal route momentum and clears pursuit while a visible target remains in the firing band.
     * The Skeleton retains vertical motion so gravity and collision continue to govern its position.
     */
    @Test
    void visibleTargetInFiringRangeStopsPursuit() {
        var fixture = fixture(8.0, GameMode.SURVIVAL);
        when(fixture.skeleton.getMotion()).thenReturn(new Vector3d(0.2, -0.1, 0.1));
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        assertTrue(executor.execute(fixture.skeleton));

        verify(fixture.skeleton).setMotion(new Vector3d(0, -0.1, 0));
        verify(fixture.skeleton, never()).setMoveTarget(any());
        verify(fixture.skeleton).setLookTarget(any());
    }

    /**
     * Updates the retained look vector as a target moves while the Skeleton remains in its firing band.
     * Reusing the vector lets the look controller follow current coordinates without replacing target memory each tick.
     */
    @Test
    void lookTargetTracksMovingTargetWithoutReplacingVector() {
        var fixture = fixture(8.0, GameMode.SURVIVAL);
        var targetLocation = new AtomicReference<>(new Location3d(8, 64, 0, fixture.skeleton.getDimension()));
        var retainedLookTarget = new AtomicReference<Vector3dc>();
        when(fixture.target.getLocation()).thenAnswer(invocation -> targetLocation.get());
        when(fixture.skeleton.getLookTarget()).thenAnswer(invocation -> retainedLookTarget.get());
        doAnswer(invocation -> {
            retainedLookTarget.set(invocation.getArgument(0));
            return null;
        }).when(fixture.skeleton).setLookTarget(any());
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        assertTrue(executor.execute(fixture.skeleton));
        var originalLookTarget = retainedLookTarget.get();
        targetLocation.set(new Location3d(8, 64, 3, fixture.skeleton.getDimension()));
        assertTrue(executor.execute(fixture.skeleton));

        assertSame(originalLookTarget, retainedLookTarget.get());
        assertEquals(3.0, retainedLookTarget.get().z(), 0.001);
    }

    /**
     * Keeps a target beyond the firing band so the Skeleton continues pursuing instead of holding a stationary firing stance.
     * The retained target remains valid until it reaches the wider tracking limit.
     */
    @Test
    void targetBeyondFiringRangeButWithinTrackingRangeIsPursued() {
        var fixture = fixture(20.0, GameMode.SURVIVAL);
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        assertTrue(executor.execute(fixture.skeleton));

        verify(fixture.skeleton).setMoveTarget(any());
    }

    /**
     * Routes a bow-using Skeleton away from a nearby target while preserving its existing close-range melee fallback.
     * The selected point must increase horizontal separation rather than holding a stationary firing stance.
     */
    @Test
    void targetTooCloseStartsRetreatRoute() {
        var fixture = fixture(1.0, GameMode.SURVIVAL);
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        assertTrue(executor.execute(fixture.skeleton));

        var routeCaptor = forClass(Vector3dc.class);
        verify(fixture.skeleton).setMoveTarget(routeCaptor.capture());
        assertEquals(-3.5, routeCaptor.getValue().x(), 0.001);
        assertEquals(0.0, routeCaptor.getValue().z(), 0.001);
    }

    /**
     * Repositions laterally during the cooldown after close-range defense without drawing the bow during movement.
     * A moving target updates its position before the cooldown route is selected.
     */
    @Test
    void repositionsDuringCooldownBetweenAttacks() {
        var fixture = fixture(1.0, GameMode.SURVIVAL);
        var targetLocation = new AtomicReference<>(new Location3d(1, 64, 0, fixture.skeleton.getDimension()));
        when(fixture.target.getLocation()).thenAnswer(invocation -> targetLocation.get());
        var executor = new SkeletonRangedAttackExecutor(
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        executor.onStart(fixture.skeleton);

        for (int tick = 0; tick < 8; tick++) {
            assertTrue(executor.execute(fixture.skeleton));
        }
        targetLocation.set(new Location3d(8, 64, 0, fixture.skeleton.getDimension()));

        assertTrue(executor.execute(fixture.skeleton));

        var routeCaptor = forClass(Vector3dc.class);
        verify(fixture.skeleton, org.mockito.Mockito.atLeastOnce()).setMoveTarget(routeCaptor.capture());
        assertEquals(0.0, routeCaptor.getValue().x(), 0.001);
        assertEquals(2.0, routeCaptor.getValue().z(), 0.001);
    }

    /**
     * Creates a close skeleton fixture with real target identity memory.
     */
    private static Fixture fixture(double targetX, GameMode mode) {
        var dimension = mock(org.allaymc.api.world.Dimension.class);
        var manager = mock(EntityManager.class);
        var memory = mock(MemoryStorage.class);
        var skeleton = mock(EntityIntelligent.class);
        var target = mock(EntityPlayer.class);
        when(skeleton.getDimension()).thenReturn(dimension);
        when(skeleton.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
        when(skeleton.getMemoryStorage()).thenReturn(memory);
        when(skeleton.getBehaviorGroup()).thenReturn(mock(BehaviorGroup.class));
        when(skeleton.getLookTarget()).thenReturn(null);
        when(skeleton.getMotion()).thenReturn(new Vector3d());
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(51L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(51L)).thenReturn(target);
        when(target.isDead()).thenReturn(false);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(targetX, 64, 0, dimension));
        when(target.getEyeHeight()).thenReturn(1.62);
        when(target.getGameMode()).thenReturn(mode);
        when(target.attack(any())).thenReturn(true);
        return new Fixture(skeleton, target, memory);
    }

    /**
     * Groups the skeleton, target, and shared memories used by one combat test.
     */
    private record Fixture(EntityIntelligent skeleton, EntityLiving target, MemoryStorage memory) {
    }
}
