package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.sound.Sound;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code FoxPounceExecutorTest} verifies the pounce's client-visible audio contract. It ensures a jump does not use
 * a sniff cue before a successful bite.
 */
class FoxPounceExecutorTest {

    /**
     * A close-range prey target makes a grounded fox pounce through the normal motion path. The jump must not emit
     * the sniff sound, which belongs to sniffing rather than leaping.
     */
    @Test
    void pounceDoesNotEmitSniffSound() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(fox.isOnGround()).thenReturn(true);
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false, true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 21; tick++) {
            executor.execute(fox);
        }

        verify(fox).setMotion(any());
        verify(dimension, never()).addSound(any(Vector3dc.class), any(Sound.class));
    }
}
