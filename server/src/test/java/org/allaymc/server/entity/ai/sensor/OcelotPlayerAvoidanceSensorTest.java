package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.Player;
import org.allaymc.api.world.Dimension;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code OcelotPlayerAvoidanceSensorTest} verifies player fear selection and stale-memory clearing.
 */
class OcelotPlayerAvoidanceSensorTest {

    /**
     * Stores a nearby visible player's runtime ID and clears it after the dimension has no eligible players.
     * The fear memory must not become an attack target or remain stale after the threat leaves.
     */
    @Test
    void tracksNearbyPlayerAndClearsFearWhenNoPlayerRemains() {
        var dimension = mock(Dimension.class);
        var ocelot = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var controller = mock(Player.class);
        var player = mock(EntityPlayer.class);
        when(ocelot.getDimension()).thenReturn(dimension);
        when(ocelot.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(ocelot.getEyeHeight()).thenReturn(1.0);
        when(ocelot.getMemoryStorage()).thenReturn(memory);
        when(dimension.getPlayers()).thenReturn(Set.of(controller), Set.of());
        when(controller.getControlledEntity()).thenReturn(player);
        when(player.isDead()).thenReturn(false);
        when(player.isPhantom()).thenReturn(false);
        when(player.getDimension()).thenReturn(dimension);
        when(player.getLocation()).thenReturn(new Location3d(3, 0, 0, dimension));
        when(player.getEyeHeight()).thenReturn(1.0);
        when(player.getRuntimeId()).thenReturn(77L);

        var sensor = new OcelotPlayerAvoidanceSensor();
        sensor.sense(ocelot);
        sensor.sense(ocelot);

        verify(memory).put(MemoryTypes.FEAR_TARGET, 77L);
        verify(memory).put(MemoryTypes.FEAR_TARGET, null);
    }
}
