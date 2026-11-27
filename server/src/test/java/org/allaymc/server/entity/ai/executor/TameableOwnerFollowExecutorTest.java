package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.pdc.PersistentDataContainer;
import org.allaymc.api.pdc.PersistentDataType;
import org.allaymc.api.utils.identifier.Identifier;
import org.allaymc.server.entity.component.animal.TameableAnimalData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code TameableOwnerFollowExecutorTest} verifies immediate route cleanup when a pet is commanded to sit.
 */
class TameableOwnerFollowExecutorTest {

    /**
     * Stops a Cat whose cached owner target remains populated after a sit command.
     * Route cleanup must happen without waiting for the periodic owner sensor.
     */
    @Test
    void sittingClearsCachedOwnerAndMovementIntentImmediately() {
        var animal = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var persistentData = mock(PersistentDataContainer.class);
        doReturn(EntityTypes.CAT).when(animal).getEntityType();
        when(animal.getPersistentDataContainer()).thenReturn(persistentData);
        when(persistentData.getOrDefault(
                any(Identifier.class),
                eq(PersistentDataType.BOOLEAN),
                eq(false)
        )).thenReturn(true);
        when(animal.getMemoryStorage()).thenReturn(memory);
        when(memory.get(MemoryTypes.OWNER_TARGET)).thenReturn(123L);

        var executor = new TameableOwnerFollowExecutor();

        assertFalse(executor.execute(animal));

        verify(memory).put(MemoryTypes.OWNER_TARGET, null);
        verify(memory).clear(MemoryTypes.MOVE_TARGET);
        verify(animal).setMoveDirectionStart(null);
        verify(animal).setMoveDirectionEnd(null);
    }
}
