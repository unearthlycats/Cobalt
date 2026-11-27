package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code GoatRamExecutorTest} verifies the charge transition when motion is cancelled.
 * The executor must not broadcast a jump or repeatedly retry the rejected impulse.
 * The regression protects cooldown state and client-facing action consistency after cancellation.
 */
class GoatRamExecutorTest {

    /**
     * Ends a prepared ram when the cancellable velocity setter rejects its impulse.
     * The attempt records cooldown and emits no jump action that would misrepresent motion.
     */
    @Test
    void cancelledChargeEndsAttemptWithoutJumpAction() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var goat = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var goatLocation = new Location3d(0, 0, 0, dimension);
        var targetLocation = new Location3d(1, 0, 0, dimension);
        when(goat.getDimension()).thenReturn(dimension);
        when(goat.getMemoryStorage()).thenReturn(memory);
        when(goat.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(goat.getLocation()).thenReturn(goatLocation);
        when(goat.getTick()).thenReturn(10L);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(44L);
        when(memory.get(MemoryTypes.GOAT_RAM_ATTACKING)).thenReturn(false);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(44L)).thenReturn(target);
        when(target.isDead()).thenReturn(false);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(targetLocation);
        when(target.getEyeHeight()).thenReturn(1.6);
        when(goat.setMotion(any())).thenReturn(false);

        var executor = new GoatRamExecutor();
        executor.onStart(goat);
        boolean running = true;
        for (int tick = 0; tick < 20; tick++) {
            running = executor.execute(goat);
        }

        assertFalse(running);
        verify(memory).put(MemoryTypes.GOAT_RAM_COOLDOWN_UNTIL, 110L);
        verify(goat, never()).applyAction(SimpleEntityAction.JUMP);
    }

    /**
     * Publishes the ram flag only after accepted charge motion and clears it when
     * the behavior stops, keeping the Bedrock client aligned with charge state.
     */
    @Test
    void acceptedChargePublishesAndThenClearsRamMetadata() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var goat = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        when(goat.getDimension()).thenReturn(dimension);
        when(goat.getMemoryStorage()).thenReturn(memory);
        when(goat.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(goat.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(goat.getTick()).thenReturn(10L);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(44L);
        when(memory.get(MemoryTypes.GOAT_RAM_ATTACKING)).thenReturn(false, true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(44L)).thenReturn(target);
        when(target.isDead()).thenReturn(false);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(5, 0, 0, dimension));
        when(target.getEyeHeight()).thenReturn(1.6);
        when(goat.setMotion(any())).thenReturn(true);

        var executor = new GoatRamExecutor();
        executor.onStart(goat);
        for (int tick = 0; tick < 20; tick++) {
            executor.execute(goat);
        }

        verify(memory).put(MemoryTypes.GOAT_RAM_ATTACKING, true);
        verify(behaviorGroup).addSyncedAction(any());

        executor.onStop(goat);

        verify(memory).put(MemoryTypes.GOAT_RAM_ATTACKING, false);
    }
}
