package org.allaymc.server.entity.component;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.component.EntityPhysicsComponent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.junit.jupiter.api.Test;
import org.joml.Vector3d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code FlyingEntityPhysicsComponentImplTest} verifies the aerial physics
 * specialization against the shared movement integrator. It protects
 * gravity-free vertical motion while ensuring ordinary entities retain the
 * base component's terrestrial gravity setting.
 */
class FlyingEntityPhysicsComponentImplTest {

    /**
     * Applies ordinary air drag to an airborne vertical velocity without
     * subtracting gravity, allowing a flight controller to hold altitude.
     * The expected velocity retains the base air-drag factor only.
     */
    @Test
    void flightMotionKeepsItsVerticalVelocityWithoutGravity() {
        var dimension = mock(Dimension.class);
        var entity = mock(Entity.class);
        when(entity.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
        when(entity.getDimension()).thenReturn(dimension);

        var physics = new FlyingEntityPhysicsComponentImpl();
        physics.thisEntity = entity;
        physics.onGround = false;
        physics.motion.set(0, 0.12, 0);

        var nextMotion = physics.updateMotion(EntityPhysicsComponent.LiquidState.NONE);

        assertFalse(physics.hasGravity());
        assertEquals(0.12 * (1 - physics.getDragFactorInAir()), nextMotion.y(), 1.0E-9);
    }

    /**
     * Creates unmodified ground physics and verifies gravity remains enabled
     * outside the aerial-specific provider. The shared component keeps
     * walking behavior unchanged.
     */
    @Test
    void ordinaryPhysicsStillUsesGravity() {
        assertTrue(new EntityPhysicsComponentImpl().hasGravity());
    }
}
