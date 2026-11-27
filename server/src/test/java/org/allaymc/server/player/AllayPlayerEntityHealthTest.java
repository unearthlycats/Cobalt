package org.allaymc.server.player;

import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.primitiveshape.PrimitiveShape;
import org.allaymc.server.network.AllayNetworkInterface;
import org.allaymc.server.network.protocol.PacketEncoder;
import org.allaymc.server.network.protocol.Protocol;
import org.allaymc.testutils.AllayTestExtension;
import org.cloudburstmc.protocol.bedrock.BedrockServerSession;
import org.cloudburstmc.protocol.bedrock.packet.AddEntityPacket;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.UpdateAttributesPacket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code AllayPlayerEntityHealthTest} verifies the spawn-time health attribute
 * packet targets and follows the entity whose spawn is being presented.
 */
@ExtendWith(AllayTestExtension.class)
class AllayPlayerEntityHealthTest {

    /**
     * Sends a living entity spawn and health attribute in order. The attribute
     * must use the spawned entity's runtime ID rather than the viewer's ID.
     */
    @Test
    void livingEntitySpawnIncludesItsHealthAttribute() {
        var entity = mock(EntityLiving.class);
        when(entity.getRuntimeId()).thenReturn(42L);
        when(entity.getHealth()).thenReturn(17f);
        when(entity.getMaxHealth()).thenReturn(30f);
        when(entity.getAttachedPrimitiveShapes()).thenReturn(Set.of());

        var spawnPacket = new AddEntityPacket();
        var healthPacket = new UpdateAttributesPacket();
        var player = new TestPlayer(spawnPacket, healthPacket);
        player.viewEntity(entity);

        assertEquals(2, player.sent.size());
        assertSame(spawnPacket, player.sent.get(0));
        assertSame(healthPacket, player.sent.get(1));
    }

    /**
     * {@code TestPlayer} captures packets while its mocked encoder returns
     * recognizable spawn and attribute packets for ordering assertions.
     */
    private static final class TestPlayer extends AllayPlayer {
        /**
         * Packets emitted by the player under test.
         */
        private final List<BedrockPacket> sent = new ArrayList<>();
        /**
         * Protocol supplying the test packet encoder.
         */
        private final Protocol protocol = mock(Protocol.class);

        /**
         * Creates a packet-capturing player with supplied entity packets.
         */
        private TestPlayer(AddEntityPacket spawnPacket, UpdateAttributesPacket healthPacket) {
            super(mock(BedrockServerSession.class), mock(AllayNetworkInterface.class));
            var encoder = mock(PacketEncoder.class);
            when(protocol.getEncoder()).thenReturn(encoder);
            when(encoder.encodeEntitySpawn(any())).thenReturn(spawnPacket);
            when(encoder.encodeAttribute(eq(42L), any())).thenReturn(healthPacket);
        }

        /**
         * Returns the protocol configured with this test's packet encoder.
         */
        @Override
        public Protocol getProtocol() {
            return protocol;
        }

        /**
         * Records packets instead of sending them to a Bedrock connection.
         */
        @Override
        public void sendPacket(BedrockPacket packet) {
            sent.add(packet);
        }

        /**
         * Skips unrelated primitive-shape packets for this entity packet test.
         */
        @Override
        public void viewPrimitiveShapes(Set<PrimitiveShape> primitiveShapes) {
        }
    }
}
