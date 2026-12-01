package org.allaymc.server.network.processor.ingame;

import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.EventBus;
import org.allaymc.api.player.Player;
import org.allaymc.api.server.Server;
import org.allaymc.server.entity.action.SwingArmAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.HandSlot;
import org.cloudburstmc.protocol.bedrock.packet.AnimatePacket;
import org.cloudburstmc.protocol.bedrock.packet.PacketSignal;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code AnimatePacketProcessorTest} verifies the client-selected hand reaches
 * the entity action broadcast while preserving the existing swing event path.
 */
class AnimatePacketProcessorTest {

    /**
     * Processes mainhand and offhand swings and verifies each hand reaches the
     * viewer action. Both packets remain handled after event dispatch.
     */
    @Test
    void forwardsSelectedHandFromInboundAnimatePacket() {
        var eventBus = mock(EventBus.class);
        var server = mock(Server.class);
        var player = mock(Player.class);
        var entity = mock(EntityPlayer.class);
        when(player.getControlledEntity()).thenReturn(entity);
        when(server.getEventBus()).thenReturn(eventBus);

        try (var serverStatic = mockStatic(Server.class)) {
            serverStatic.when(Server::getInstance).thenReturn(server);

            for (var hand : HandSlot.values()) {
                var packet = new AnimatePacket();
                packet.setAction(AnimatePacket.Action.SWING_ARM);
                packet.setHand(hand);
                assertEquals(PacketSignal.HANDLED, new AnimatePacketProcessor().handleAsync(player, packet, 0));
                verify(entity).applyAction(new SwingArmAction(hand));
            }

            verify(eventBus, times(HandSlot.values().length)).callEvent(any());
        }
    }
}
