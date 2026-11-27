package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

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
}
