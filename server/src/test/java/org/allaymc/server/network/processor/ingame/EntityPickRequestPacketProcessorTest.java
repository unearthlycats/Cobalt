package org.allaymc.server.network.processor.ingame;

import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.player.Player;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.World;
import org.allaymc.api.world.manager.EntityManager;
import org.cloudburstmc.protocol.bedrock.packet.EntityPickRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.PacketSignal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code EntityPickRequestPacketProcessorTest} verifies that requests for runtime IDs absent from the player's current
 * dimension are rejected without dereferencing or mutating an entity.
 */
class EntityPickRequestPacketProcessorTest {

    /**
     * Sends a stale runtime ID through asynchronous admission and synchronous lookup. Admission must defer without
     * touching world membership, and the world-thread lookup must safely reject the absent entity.
     */
    @Test
    void missingRuntimeEntityIdIsRejectedSafely() {
        long requestedRuntimeId = 481L;
        var player = mock(Player.class);
        var controlledEntity = mock(EntityPlayer.class);
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var packet = new EntityPickRequestPacket();
        packet.setRuntimeEntityId(requestedRuntimeId);
        when(player.getControlledEntity()).thenReturn(controlledEntity);
        when(controlledEntity.getGameMode()).thenReturn(GameMode.CREATIVE);
        when(controlledEntity.getDimension()).thenReturn(dimension);
        when(controlledEntity.getWorld()).thenReturn(mock(World.class));
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(entityManager.getEntity(requestedRuntimeId)).thenReturn(null);

        var processor = new EntityPickRequestPacketProcessor();
        var result = processor.handleAsync(player, packet, 0);

        assertEquals(PacketSignal.UNHANDLED, result);
        verifyNoInteractions(player);
        processor.handleSync(player, packet, 0);
        verify(entityManager).getEntity(requestedRuntimeId);
    }

    /**
     * Delivers an entity-pick packet after the player's controlled entity has disappeared. Synchronous handling must
     * log and return without dereferencing the absent entity or consulting dimension membership.
     */
    @Test
    void missingControlledEntityIsRejectedSafely() {
        var player = mock(Player.class);
        var packet = new EntityPickRequestPacket();
        packet.setRuntimeEntityId(482L);
        when(player.getControlledEntity()).thenReturn(null);

        new EntityPickRequestPacketProcessor().handleSync(player, packet, 0);

        verify(player).getControlledEntity();
        verify(player).getOriginName();
        verifyNoMoreInteractions(player);
    }
}
