package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code FleeFromEntityExecutorTest} verifies stable escape routing while a sensor refreshes fear memory.
 * The test ensures a repeated runtime ID does not trigger a new path request merely because its boxed value changes.
 */
class FleeFromEntityExecutorTest {

    /**
     * Keeps the same escape route when repeated sensor writes supply distinct Long objects for one runtime ID.
     * Route recalculation should follow threat movement or identity changes, not Java object identity.
     */
    @Test
    void repeatedTargetIdentityDoesNotRefreshRoute() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var memory = mock(MemoryStorage.class);
        var group = mock(BehaviorGroup.class);
        var entity = mock(EntityIntelligent.class);
        var threat = mock(Entity.class);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(entity.getBehaviorGroup()).thenReturn(group);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(1000L)).thenReturn(threat);
        when(threat.getDimension()).thenReturn(dimension);
        when(threat.getLocation()).thenReturn(new Location3d(2, 0, 0, dimension));
        when(threat.isDead()).thenReturn(false);
        when(memory.get(MemoryTypes.FEAR_TARGET)).thenReturn(Long.valueOf(1000), Long.valueOf(1000));

        var executor = new FleeFromEntityExecutor();
        executor.onStart(entity);
        executor.execute(entity);
        executor.execute(entity);

        verify(entity, times(1)).setMoveTarget(org.mockito.ArgumentMatchers.any());
        verify(group, times(1)).setRouteUpdateRequired(true);
    }
}
