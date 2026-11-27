package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code AiMovementDisplacementTest} verifies that a controller-facing route
 * creates a nonzero horizontal velocity proposal rather than only retaining
 * navigation memory. It bridges route intent to the physics setter contract.
 */
class AiMovementDisplacementTest {

    /**
     * Converts a five-block eastbound route into a positive X velocity and
     * verifies a mocked entity displacement remains meaningful after one tick.
     */
    @Test
    void walkingRouteProducesMeaningfulHorizontalDisplacement() {
        var entity = mock(EntityIntelligent.class);
        var location = new Location3d(0.5, 64, 0.5, null);
        when(entity.getLastDamageTime()).thenReturn(0L);
        when(entity.getTick()).thenReturn(1L);
        when(entity.getLastDamage()).thenReturn(null);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(5.5, 64, 0.5));
        when(entity.getLocation()).thenReturn(location);
        when(entity.getMovementSpeed()).thenReturn(0.10f);
        when(entity.getMotion()).thenReturn(new Vector3d());
        when(entity.isOnGround()).thenReturn(false);

        assertTrue(new WalkController().control(entity));

        var x = ArgumentCaptor.forClass(Double.class);
        var y = ArgumentCaptor.forClass(Double.class);
        var z = ArgumentCaptor.forClass(Double.class);
        verify(entity).addMotion(x.capture(), y.capture(), z.capture());
        double newX = location.x() + x.getValue();
        double distance = Math.abs(newX - location.x());
        assertTrue(distance > 0.05, "AI route should create more than 0.05 blocks of X displacement");
    }
}
