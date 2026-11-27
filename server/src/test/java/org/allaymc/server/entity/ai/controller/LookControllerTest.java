package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.mockito.ArgumentCaptor.forClass;

/**
 * {@code LookControllerTest} verifies smooth independent head turning, return-to-body behavior, and suppression of
 * unchanged rotation updates. These cases protect idle looks from snapping the body or emitting redundant movement.
 */
class LookControllerTest {

    /**
     * Turns the head toward an offset target by one bounded step while keeping the entity's body yaw unchanged.
     * The captured location request carries the head update through the existing movement broadcast path.
     */
    @Test
    void targetLookSmoothlyChangesHeadWithoutTurningBody() {
        var entity = createHeadedAnimal(0, new Vector3d(10, 65, 0));
        var controller = new LookController(true, false);

        controller.control(entity);

        verify((EntityHeadYawComponent) entity).setHeadYaw(-12.0);
        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(0.0, locationCaptor.getValue().yaw());
        assertEquals(0.0, locationCaptor.getValue().pitch());
    }

    /**
     * Moves a head back toward body yaw gradually after the look target disappears.
     * This prevents a completed idle glance from leaving the head permanently offset.
     */
    @Test
    void missingLookTargetReturnsHeadTowardBody() {
        var entity = createHeadedAnimal(60, null);
        var controller = new LookController(true, false);

        controller.control(entity);

        verify((EntityHeadYawComponent) entity).setHeadYaw(48.0);
    }

    /**
     * Leaves the entity untouched when body, head, and pitch rotations already match their desired values.
     * Avoiding an identical location request also avoids an unnecessary move event and viewer packet.
     */
    @Test
    void unchangedRotationDoesNotRequestMovementUpdate() {
        var entity = createHeadedAnimal(0, null);
        var controller = new LookController(true, false);

        controller.control(entity);

        verify(entity, never()).trySetLocation(any());
    }

    /**
     * Follows a sharply changed route direction without snapping the body to the segment in one control tick.
     * The bound preserves coherent route-facing movement while avoiding abrupt turns between nearby destinations.
     */
    @Test
    void routeTurnsBodyYawByBoundedStep() {
        var entity = createHeadedAnimal(0, null);
        var routeEnd = new Vector3d(10, 64, 0);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(routeEnd);
        var controller = new LookController(false, true, 24);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        double desiredYaw = MathUtils.getYawFromVector(new Vector3d(10, 0, 0));
        assertEquals(Math.copySign(24.0, desiredYaw), locationCaptor.getValue().yaw());
    }

    /**
     * Keeps direct route alignment for existing controller construction that does not request gradual body turns.
     * This guards non-passive registrations against inheriting the farm-animal rotation profile.
     */
    @Test
    void defaultConstructorKeepsDirectRouteAlignment() {
        var entity = createHeadedAnimal(0, null);
        var routeEnd = new Vector3d(10, 64, 0);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(routeEnd);
        var controller = new LookController(false, true);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(MathUtils.getYawFromVector(new Vector3d(10, 0, 0)), locationCaptor.getValue().yaw());
    }

    /**
     * Creates an intelligent test animal with an independent head-yaw component and configurable look target.
     */
    private EntityIntelligent createHeadedAnimal(double headYaw, Vector3dc lookTarget) {
        var entity = mock(EntityIntelligent.class, withSettings().extraInterfaces(EntityHeadYawComponent.class));
        when(entity.getLocation()).thenReturn(new Location3d(0, 64, 0, 0, 0, null));
        when(entity.getLookTarget()).thenReturn(lookTarget);
        when(entity.getEyeHeight()).thenReturn(1.0);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(entity.hasMoveDirection()).thenReturn(false);
        when(((EntityHeadYawComponent) entity).getHeadYaw()).thenReturn(headYaw);
        when(entity.trySetLocation(any())).thenReturn(true);
        return entity;
    }
}
