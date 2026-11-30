package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;
import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code WalkControllerTest} verifies route steering yields to knockback,
 * corrects ordinary velocity, and recovers from stalled waypoint progress.
 */
class WalkControllerTest {

    /**
     * An active behavior claim suppresses only the controller's obstacle impulse. The route must still produce
     * horizontal steering so jump ownership does not freeze movement.
     */
    @Test
    void activeJumpClaimSuppressesObstacleJumpWithoutStoppingWalking() {
        var group = mock(BehaviorGroup.class);
        when(group.hasActiveControlClaim(BehaviorControl.JUMP)).thenReturn(true);
        var entity = entityWithRaisedWaypoint(group);

        assertTrue(new WalkController().control(entity));

        verify(entity).addMotion(anyDouble(), eq(0.0), anyDouble());
    }

    /**
     * Ground navigation retains its obstacle jump when no behavior owns JUMP. This guards the existing route-climbing
     * path while adding scheduler awareness.
     */
    @Test
    void obstacleJumpRunsWhenNoBehaviorClaimsJump() {
        var entity = entityWithRaisedWaypoint(mock(BehaviorGroup.class));

        assertTrue(new WalkController().control(entity));

        verify(entity).addMotion(anyDouble(), eq(0.55), anyDouble());
    }

    /**
     * Keeps motion untouched during the damage hold and after it while a large horizontal impulse remains, then confirms
     * route control resumes after that impulse dissipates. The three observations isolate both recovery protections.
     */
    @Test
    void damageHoldPreservesMotionThenAllowsWalking() {
        var entity = mock(EntityIntelligent.class);
        var damage = DamageContainer.entityAttack(mock(Entity.class), 1);
        damage.setKnockbackVertical(0);
        when(entity.getLastDamageTime()).thenReturn(10L);
        when(entity.getLastDamage()).thenReturn(damage);
        when(entity.getTick()).thenReturn(11L, 21L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(5, 64, 0.5));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getMotion()).thenReturn(
                new Vector3d(0.5, 0, 0),
                new Vector3d(0.5, 0, 0),
                new Vector3d(0.5, 0, 0)
        );
        when(entity.isOnGround()).thenReturn(false);

        var controller = new WalkController();
        assertFalse(controller.control(entity));
        verify(entity, never()).addMotion(anyDouble(), anyDouble(), anyDouble());

        assertFalse(controller.control(entity));
        verify(entity, never()).addMotion(anyDouble(), anyDouble(), anyDouble());

        when(entity.getTick()).thenReturn(22L);
        when(entity.getMotion()).thenReturn(new Vector3d(0, 0, 0));
        assertTrue(controller.control(entity));
        verify(entity).addMotion(anyDouble(), anyDouble(), anyDouble());
    }

    /**
     * Preserves an upward sourced impulse after the ordinary tick hold expires and resumes route steering only after landing.
     * This guards the launch arc from a controller overwrite while still allowing AI movement to recover.
     */
    @Test
    void upwardKnockbackHoldEndsOnLanding() {
        var entity = mock(EntityIntelligent.class);
        var group = mock(BehaviorGroup.class);
        var dimension = mock(org.allaymc.api.world.Dimension.class);
        var blockState = mock(BlockState.class);
        var blockStateData = mock(BlockStateData.class);
        var damage = DamageContainer.entityAttack(mock(Entity.class), 1);
        damage.setKnockbackVertical(0.8);
        when(entity.getBehaviorGroup()).thenReturn(group);
        when(group.hasActiveControlClaim(BehaviorControl.JUMP)).thenReturn(false);
        when(entity.getDimension()).thenReturn(dimension);
        when(dimension.getBlockState(0, 64, 0)).thenReturn(blockState);
        doReturn(blockStateData).when(blockState).getBlockStateData();
        when(blockStateData.hasCollision()).thenReturn(false);
        when(entity.getLastDamageTime()).thenReturn(10L);
        when(entity.getLastDamage()).thenReturn(damage);
        when(entity.getTick()).thenReturn(11L, 30L, 31L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(5, 64, 0.5));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getAABB()).thenReturn(new AABBd(0, 0, 0, 0.6, 1.8, 0.6));
        when(entity.getStepHeight()).thenReturn(0.6);
        when(entity.getMotion()).thenReturn(
                new Vector3d(0.1, 0.8, 0),
                new Vector3d(0.1, -0.1, 0),
                new Vector3d(0, 0, 0)
        );
        when(entity.isOnGround()).thenReturn(false, false, true);

        var controller = new WalkController();
        assertFalse(controller.control(entity));
        assertFalse(controller.control(entity));
        verify(entity, never()).addMotion(anyDouble(), anyDouble(), anyDouble());

        assertTrue(controller.control(entity));
        verify(entity).addMotion(anyDouble(), eq(0.0), anyDouble());
    }

    /**
     * Keeps route control active after a periodic fire tick, whose container
     * updates damage time but supplies no attacker or knockback source.
     */
    @Test
    void fireTickDamageDoesNotPauseRouteSteering() {
        var entity = mock(EntityIntelligent.class);
        when(entity.getLastDamageTime()).thenReturn(10L);
        when(entity.getLastDamage()).thenReturn(DamageContainer.fireTick(1));
        when(entity.getTick()).thenReturn(11L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(5, 64, 0.5));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.isOnGround()).thenReturn(false);

        assertTrue(new WalkController().control(entity));
        verify(entity).addMotion(anyDouble(), anyDouble(), anyDouble());
    }

    /**
     * Keeps ordinary walking velocity under active route control while preserving the separate guard for large impulses.
     * This catches the former threshold that skipped every other steering update after normal walking motion was applied.
     */
    @Test
    void ordinaryWalkingVelocityDoesNotTriggerImpulseGuard() {
        var entity = mock(EntityIntelligent.class);
        when(entity.getLastDamageTime()).thenReturn(0L);
        when(entity.getTick()).thenReturn(1L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(5, 64, 5.5));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(entity.isOnGround()).thenReturn(false);

        assertTrue(new WalkController().control(entity));
        verify(entity).addMotion(anyDouble(), eq(0.0), anyDouble());
    }

    /**
     * Confirms bounded acceleration and turning produce gradual pursuit velocity instead of replacing its direction at a corner.
     * The second request must still be turning toward the new westbound segment rather than instantly following it.
     */
    @Test
    void configuredSteeringRampsSpeedAndTurnsGradually() {
        var entity = mock(EntityIntelligent.class);
        var eastbound = new Vector3d(5, 64, 0.5);
        var westbound = new Vector3d(-5, 64, 0.5);
        when(entity.getLastDamageTime()).thenReturn(0L);
        when(entity.getTick()).thenReturn(1L, 2L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(eastbound, westbound);
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getMotion()).thenReturn(new Vector3d(), new Vector3d(0.0101684, 0, 0.0228386));
        when(entity.isOnGround()).thenReturn(false);

        var controller = new WalkController(0.025, 24);
        assertTrue(controller.control(entity));
        assertTrue(controller.control(entity));

        var xDeltas = ArgumentCaptor.forClass(Double.class);
        var zDeltas = ArgumentCaptor.forClass(Double.class);
        verify(entity, times(2)).addMotion(xDeltas.capture(), eq(0.0), zDeltas.capture());
        var secondMotionX = 0.0101684 + xDeltas.getAllValues().get(1);
        var secondMotionZ = 0.0228386 + zDeltas.getAllValues().get(1);
        assertEquals(0.0, secondMotionX, 0.001);
        assertEquals(0.05, secondMotionZ, 0.001);
    }

    /**
     * Requests route refreshes after stationary control calls and doubles the timeout after the same target stalls again.
     * Keeping the entity stationary isolates backoff from pathfinding and collision implementation details.
     */
    @Test
    void stationaryRouteRequestsRecalculationAfterProgressTimeout() {
        var entity = mock(EntityIntelligent.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getLastDamageTime()).thenReturn(0L);
        when(entity.getTick()).thenReturn(1L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(5, 64, 0.5));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.isOnGround()).thenReturn(false);

        var controller = new WalkController();
        for (int tick = 0; tick <= WalkController.ROUTE_STUCK_TICKS; tick++) {
            controller.control(entity);
        }

        verify(behaviorGroup).setRouteUpdateRequired(true);

        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(6, 64, 0.5));
        for (int tick = 0; tick < WalkController.ROUTE_STUCK_TICKS * 2; tick++) {
            controller.control(entity);
        }
        verify(behaviorGroup).setRouteUpdateRequired(true);

        controller.control(entity);
        verify(behaviorGroup, times(2)).setRouteUpdateRequired(true);
    }

    /**
     * Creates a grounded entity facing a nearby raised waypoint.
     */
    private static EntityIntelligent entityWithRaisedWaypoint(BehaviorGroup behaviorGroup) {
        var entity = mock(EntityIntelligent.class);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getLastDamageTime()).thenReturn(0L);
        when(entity.getTick()).thenReturn(1L);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(1.5, 65, 0.5));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getMovementSpeed()).thenReturn(0.1f);
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.getAABB()).thenReturn(new AABBd(0, 0, 0, 0.6, 1.8, 0.6));
        when(entity.getStepHeight()).thenReturn(0.6);
        when(entity.isOnGround()).thenReturn(true);
        return entity;
    }
}
