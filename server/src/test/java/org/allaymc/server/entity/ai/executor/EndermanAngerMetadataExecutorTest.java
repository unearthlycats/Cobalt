package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code EndermanAngerMetadataExecutorTest} verifies that target acquisition and loss publish Enderman state changes.
 * The tests ensure stable target presence does not enqueue repeated packets and that publication stays on the
 * behavior group's synchronized action path.
 */
class EndermanAngerMetadataExecutorTest {

    /**
     * Queues one state update for each anger transition and none while target presence remains unchanged.
     * Running the queued actions must call the entity's state broadcast method exactly once per transition.
     */
    @Test
    void publishesOnlyAngerTransitionsThroughSyncedActions() {
        var entity = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var group = mock(BehaviorGroup.class);
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(entity.getBehaviorGroup()).thenReturn(group);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(null, 41L, 41L, null);

        var executor = new EndermanAngerMetadataExecutor();
        executor.onStart(entity);

        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));
        assertTrue(executor.execute(entity));

        var actions = ArgumentCaptor.forClass(Runnable.class);
        verify(group, times(2)).addSyncedAction(actions.capture());
        actions.getAllValues().forEach(Runnable::run);
        verify(entity, times(2)).broadcastState();
    }
}
