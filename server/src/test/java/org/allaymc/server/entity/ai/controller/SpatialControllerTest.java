package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code SpatialControllerTest} verifies that 3D steering sets bounded motion
 * and never performs a competing location-orientation update. The test protects
 * movement ownership from SpatialController and LookController fighting.
 */
class SpatialControllerTest {

    /**
     * Approaches a 3D endpoint by one bounded positive velocity proposal.
     * The entity must receive motion but no direct pitch or yaw location update.
     */
    @Test
    void spatialSteeringOnlyWritesMotion() {
        var entity = mock(EntityIntelligent.class);
        var location = new Location3d(0, 64, 0, null);
        when(entity.getLocation()).thenReturn(location);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(2, 66, 0));
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.setMotion(any())).thenReturn(true);

        var controller = new SpatialController(0.025, 0.20);

        assertTrue(controller.control(entity));
        verify(entity).setMotion(any());
        verify(entity, never()).trySetLocation(any());
    }

    /**
     * Steers toward an elevated diagonal endpoint with one acceleration-bounded
     * vector proposal, proving all three motion axes participate in flight movement.
     * The captured proposal must stay within the configured acceleration limit.
     */
    @Test
    void steeringAcceleratesTowardAnElevatedEndpoint() {
        var entity = mock(EntityIntelligent.class);
        when(entity.getLocation()).thenReturn(new Location3d(0, 64, 0, null));
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(2, 66, 2));
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.setMotion(any())).thenReturn(true);

        assertTrue(new SpatialController(0.025, 0.20).control(entity));

        var proposal = ArgumentCaptor.forClass(Vector3dc.class);
        verify(entity).setMotion(proposal.capture());
        assertTrue(proposal.getValue().x() > 0);
        assertTrue(proposal.getValue().y() > 0);
        assertTrue(proposal.getValue().z() > 0);
        assertTrue(proposal.getValue().length() <= 0.0250001);
    }

    /**
     * Routes an airborne entity horizontally at its current elevation. The
     * controller must add only horizontal motion so flight can hold altitude.
     */
    @Test
    void horizontalSteeringMaintainsTheRequestedAltitude() {
        var entity = mock(EntityIntelligent.class);
        when(entity.getLocation()).thenReturn(new Location3d(0, 64, 0, null));
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(3, 64, 0));
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.setMotion(any())).thenReturn(true);

        assertTrue(new SpatialController(0.025, 0.20).control(entity));

        var proposal = ArgumentCaptor.forClass(Vector3dc.class);
        verify(entity).setMotion(proposal.capture());
        assertTrue(proposal.getValue().x() > 0);
        assertTrue(Math.abs(proposal.getValue().y()) < 1.0E-9);
    }

    /**
     * Keeps horizontal travel while requesting descent when the route endpoint
     * is below the entity, protecting independent vertical steering. The
     * captured vector must retain both horizontal and downward components.
     */
    @Test
    void steeringCanDescendWhileMovingHorizontally() {
        var entity = mock(EntityIntelligent.class);
        when(entity.getLocation()).thenReturn(new Location3d(0, 64, 0, null));
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(3, 62, 0));
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.setMotion(any())).thenReturn(true);

        assertTrue(new SpatialController(0.025, 0.20).control(entity));

        var proposal = ArgumentCaptor.forClass(Vector3dc.class);
        verify(entity).setMotion(proposal.capture());
        assertTrue(proposal.getValue().x() > 0);
        assertTrue(proposal.getValue().y() < 0);
    }

    /**
     * Brakes gradually after route removal instead of instantly erasing
     * airborne momentum, preventing abrupt stops during idle transitions. A
     * nonzero remainder preserves natural coasting until later calls finish braking.
     */
    @Test
    void missingRouteBrakesOverMultipleControlCalls() {
        var entity = mock(EntityIntelligent.class);
        when(entity.getMoveDirectionEnd()).thenReturn(null);
        when(entity.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(entity.setMotion(any())).thenReturn(true);

        assertTrue(new SpatialController(0.025, 0.20).control(entity));

        var proposal = ArgumentCaptor.forClass(Vector3dc.class);
        verify(entity).setMotion(proposal.capture());
        assertTrue(proposal.getValue().x() > 0);
        assertTrue(proposal.getValue().x() < 0.1);
    }

    /**
     * Yields route steering during sourced knockback so the initial impulse
     * remains intact. No competing controller motion may be submitted.
     */
    @Test
    void sourcedKnockbackTemporarilyOwnsFlightMotion() {
        var entity = mock(EntityIntelligent.class);
        var damage = mock(DamageContainer.class);
        when(entity.getTick()).thenReturn(10L);
        when(entity.getLastDamageTime()).thenReturn(5L);
        when(entity.getLastDamage()).thenReturn(damage);
        when(damage.isHasKnockback()).thenReturn(true);
        when(damage.getKnockbackSource()).thenReturn(new Vector3d(1, 0, 0));

        assertFalse(new SpatialController(0.025, 0.20).control(entity));

        verify(entity, never()).setMotion(any());
    }
}
