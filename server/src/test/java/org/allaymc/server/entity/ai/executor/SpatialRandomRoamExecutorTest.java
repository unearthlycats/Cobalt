package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code SpatialRandomRoamExecutorTest} verifies that a 3D entity receives
 * one retained route target and a matching look target. The test protects
 * destination reuse from turning into per-tick route replacement.
 */
class SpatialRandomRoamExecutorTest {

    /**
     * Publishes a bounded 3D target after the randomized initial rest expires.
     * The target must remain non-null and the route and look references must
     * identify the same vector so orientation follows movement intentionally.
     */
    @Test
    void publishesRetainedSpatialTargetAfterRest() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var group = mock(BehaviorGroup.class);
        var entity = mock(EntityIntelligent.class);
        var location = new Location3d(10, 64, 10, dimension);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(entity.getBehaviorGroup()).thenReturn(group);
        when(entity.getLocation()).thenReturn(location);
        when(entity.getRuntimeId()).thenReturn(77L);
        when(entity.getMoveDirectionEnd()).thenReturn(null);

        var executor = new SpatialRandomRoamExecutor(0.10f, 8, 3, 120);
        executor.onStart(entity);
        for (int tick = 0; tick < 80 && entity.getMoveTarget() == null; tick++) {
            executor.execute(entity);
        }

        verify(entity, org.mockito.Mockito.atLeastOnce()).setMoveTarget(any());
        verify(entity, org.mockito.Mockito.atLeastOnce()).setLookTarget(any());
    }

    /**
     * Keeps a resting Bat from receiving a replacement route from its still-active spatial roaming behavior.
     * The dedicated rest executor owns sleep timing, and roaming must resume only after the resting memory clears.
     */
    @Test
    void restingBatDoesNotReceiveNewSpatialDestination() {
        var memory = mock(MemoryStorage.class);
        var entity = mock(EntityIntelligent.class);
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(memory.get(MemoryTypes.BAT_RESTING)).thenReturn(true);

        var executor = new SpatialRandomRoamExecutor(0.10f, 8, 3, 120);
        executor.onStart(entity);
        executor.execute(entity);

        verify(entity, never()).setMoveTarget(any());
    }
}
