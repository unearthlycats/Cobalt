package org.allaymc.server.entity.component;

import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.world.WorldViewer;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * {@code EntityLivingComponentHealthSyncTest} checks viewer notification when
 * maximum health changes after the living entity has been attached.
 */
class EntityLivingComponentHealthSyncTest {

    /**
     * Publishes a changed maximum health to current viewers but avoids sending
     * another attribute update when the configured maximum remains unchanged.
     */
    @Test
    void maxHealthChangesNotifyViewersOnlyWhenTheMaximumChanges() {
        var component = new EntityLivingComponentImpl();
        var entity = mock(EntityLiving.class);
        var viewer = mock(WorldViewer.class);
        component.thisEntity = entity;
        doAnswer(invocation -> {
            Consumer<WorldViewer> consumer = invocation.getArgument(0);
            consumer.accept(viewer);
            return null;
        }).when(entity).forEachViewers(any());

        component.setMaxHealth(30);
        component.setMaxHealth(30);

        verify(viewer, times(1)).viewEntityHealth(entity);
    }
}
