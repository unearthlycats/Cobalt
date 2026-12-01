package org.allaymc.server.network.protocol.v2225;

import io.netty.buffer.Unpooled;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.action.CriticalHit;
import org.allaymc.api.entity.action.EntityAction;
import org.allaymc.api.entity.action.EnchantedHit;
import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.server.entity.action.SwingArmAction;
import org.allaymc.server.network.protocol.PacketEncoder;
import org.allaymc.server.network.protocol.ProtocolData;
import org.allaymc.server.network.protocol.RecipeTable;
import org.allaymc.server.network.protocol.v766.PacketEncoder_v766_NetEase;
import org.allaymc.server.network.protocol.v818.PacketEncoder_v818;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.v766_netease.Bedrock_v766_NetEase;
import org.cloudburstmc.protocol.bedrock.codec.v818.Bedrock_v818;
import org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225;
import org.cloudburstmc.protocol.bedrock.data.definitions.DimensionDefinition;
import org.cloudburstmc.protocol.bedrock.data.inventory.HandSlot;
import org.cloudburstmc.protocol.bedrock.packet.AnimatePacket;
import org.cloudburstmc.protocol.bedrock.packet.DimensionDataPacket;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code PacketEncoderV2225Test} verifies dimension cloud mappings and their
 * encoding through the checked-in Bedrock 1.26.60 protocol codec.
 */
class PacketEncoderV2225Test {
    /**
     * Checks cloud settings for vanilla and custom dimensions. The mapping must
     * retain inherited biome and pack metadata while applying the v2225 fields.
     */
    @Test
    void appliesExpectedCloudSettingsPerDimensionIdentifier() {
        var packId = UUID.randomUUID();
        var customPackId = UUID.randomUUID();
        var overworldDefinition =
                new DimensionDefinition("minecraft:overworld", 320, -64, 1, 0, packId, "minecraft:plains");
        var overworld = PacketEncoder_v2225.withCloudSettings(
                overworldDefinition
        );
        var nether = PacketEncoder_v2225.withCloudSettings(
                new DimensionDefinition("minecraft:nether", 128, 0, 2, 1, packId, "minecraft:hell")
        );
        var end = PacketEncoder_v2225.withCloudSettings(
                new DimensionDefinition("minecraft:the_end", 256, 0, 3, 2, packId, "minecraft:the_end")
        );
        var custom = PacketEncoder_v2225.withCloudSettings(
                new DimensionDefinition("allay:sky", 384, 0, 4, 3, customPackId, "minecraft:plains")
        );

        assertEquals(192, overworld.cloudHeight());
        assertTrue(overworld.renderClouds());
        assertEquals(overworldDefinition.id(), overworld.id());
        assertEquals(overworldDefinition.maximumHeight(), overworld.maximumHeight());
        assertEquals(overworldDefinition.minimumHeight(), overworld.minimumHeight());
        assertEquals(overworldDefinition.generatorType(), overworld.generatorType());
        assertEquals(overworldDefinition.dimensionType(), overworld.dimensionType());
        assertEquals(overworldDefinition.packId(), overworld.packId());
        assertEquals("minecraft:plains", overworld.defaultBiome());

        assertEquals(0, nether.cloudHeight());
        assertFalse(nether.renderClouds());
        assertEquals("minecraft:hell", nether.defaultBiome());

        assertEquals(0, end.cloudHeight());
        assertFalse(end.renderClouds());
        assertEquals("minecraft:the_end", end.defaultBiome());

        assertEquals(192, custom.cloudHeight());
        assertTrue(custom.renderClouds());
        assertEquals(customPackId, custom.packId());
    }

    /**
     * Round-trips dimension definitions through the exact Bedrock v2225 codec.
     * The decoded packet must retain cloud height and visibility fields from
     * the wire.
     */
    @Test
    void v2225CodecRoundTripsDimensionDataWithCloudSettings() {
        var packet = new DimensionDataPacket();
        var zeroPackId = new UUID(0, 0);
        packet.getDefinitions().add(PacketEncoder_v2225.withCloudSettings(
                new DimensionDefinition("allay:cloud_test", 320, -64, 1, 0, zeroPackId, "minecraft:plains")
        ));
        packet.getDefinitions().add(PacketEncoder_v2225.withCloudSettings(
                new DimensionDefinition("minecraft:nether", 128, 0, 2, 1, zeroPackId, "minecraft:hell")
        ));

        var codec = codec(2225);
        var helper = codec.createHelper();
        var buffer = Unpooled.buffer();
        try {
            codec.tryEncode(helper, buffer, packet);
            int packetId = codec.getPacketDefinition(DimensionDataPacket.class).id();
            var decoded = assertInstanceOf(DimensionDataPacket.class, codec.tryDecode(helper, buffer, packetId));
            assertEquals(packet.getDefinitions(), decoded.getDefinitions());
        } finally {
            // Release the test buffer after codec or assertion failures so later tests do not retain its allocation.
            buffer.release();
        }
    }

    /**
     * Encodes mainhand and offhand player swings through v2225 and checks each
     * complete payload byte, including the hand byte after legacy animation fields.
     * Exact arrays protect the declared field order and both hand ordinals.
     */
    @Test
    void serializesSwingHandAfterLegacyAnimateFields() {
        var entity = mock(EntityPlayer.class);
        when(entity.getRuntimeId()).thenReturn(123L);
        var mainhand = encodeEntityAction(
                entity,
                new SwingArmAction(HandSlot.MAINHAND),
                2225
        );
        var defaultMainhand = encodeEntityAction(entity, SimpleEntityAction.SWING_ARM, 2225);
        var offhand = encodeEntityAction(
                entity,
                new SwingArmAction(HandSlot.OFFHAND),
                2225
        );

        assertArrayEquals(new byte[]{1, 123, 0, 0, 0, 0, 0, 0}, encodePacket(2225, mainhand));
        assertArrayEquals(encodePacket(2225, mainhand), encodePacket(2225, defaultMainhand));
        assertArrayEquals(new byte[]{1, 123, 0, 0, 0, 0, 0, 1}, encodePacket(2225, offhand));
    }

    /**
     * Encodes a player swing for its own v2225 connection and verifies the hand
     * and runtime ID remain present. The older v818 encoder still suppresses it.
     */
    @Test
    void echoesSelfSwingForV2225ButNotOlderCodecs() {
        var entity = mock(EntityPlayer.class);
        when(entity.getRuntimeId()).thenReturn(123L);
        var action = new SwingArmAction(HandSlot.OFFHAND);

        var selfPacket = encodeEntityAction(entity, action, 2225, true);

        assertArrayEquals(new byte[]{1, 123, 0, 0, 0, 0, 0, 1}, encodePacket(2225, selfPacket));
        assertTrue(encoder(818).encodeEntityAction(entity, action, true).isEmpty());
    }

    /**
     * Encodes wake-up and both hit animations through v2225 and verifies their
     * shifted action IDs, data values, default hand, and exact field ordering.
     * The expected arrays assert every serialized byte rather than packet getters.
     */
    @Test
    void serializesWakeUpAndCriticalAnimationsWithV2225ActionIds() {
        var entity = mock(Entity.class);
        when(entity.getRuntimeId()).thenReturn(123L);
        var wakeUp = encodeEntityAction(entity, SimpleEntityAction.WAKE_UP, 2225);
        var critical = encodeEntityAction(entity, new CriticalHit(2), 2225);
        var magicCritical = encodeEntityAction(entity, new EnchantedHit(3), 2225);

        assertArrayEquals(new byte[]{3, 123, 0, 0, 0, 0, 0, 0}, encodePacket(2225, wakeUp));
        assertArrayEquals(new byte[]{4, 123, 0, 0, 0, 64, 0, 0}, encodePacket(2225, critical));
        assertArrayEquals(new byte[]{5, 123, 0, 0, 64, 64, 0, 0}, encodePacket(2225, magicCritical));
    }

    /**
     * Sends offhand-marked swings through the oldest supported codecs and
     * verifies both legacy payloads omit the v2225 hand byte.
     * This guards international and NetEase clients against the newer field.
     */
    @Test
    void olderCodecsDoNotSerializeV2225HandField() {
        var entity = mock(EntityPlayer.class);
        when(entity.getRuntimeId()).thenReturn(123L);
        var internationalPacket = encodeEntityAction(
                entity,
                new SwingArmAction(HandSlot.OFFHAND),
                818
        );
        var neteasePacket = encodeEntityAction(
                entity,
                new SwingArmAction(HandSlot.OFFHAND),
                766
        );

        assertArrayEquals(new byte[]{2, 123}, encodePacket(818, internationalPacket));
        assertArrayEquals(new byte[]{2, 123}, encodePacket(766, neteasePacket));
    }

    /**
     * Creates the single animation packet produced for a non-self action using
     * the requested protocol encoder and supplied entity identity.
     */
    private static AnimatePacket encodeEntityAction(Entity entity, EntityAction action, int protocolVersion) {
        return encodeEntityAction(entity, action, protocolVersion, false);
    }

    /**
     * Creates the single animation packet produced for the requested recipient
     * mode, preserving the encoder's self-echo decision for this protocol.
     */
    private static AnimatePacket encodeEntityAction(
            Entity entity,
            EntityAction action,
            int protocolVersion,
            boolean self
    ) {
        var packets = encoder(protocolVersion).encodeEntityAction(entity, action, self);
        assertEquals(1, packets.size());
        return assertInstanceOf(AnimatePacket.class, packets.iterator().next());
    }

    /**
     * Serializes one animation payload with the selected protocol codec and
     * releases its temporary buffer even when encoding or assertions fail.
     */
    private static byte[] encodePacket(int protocolVersion, AnimatePacket packet) {
        var codec = codec(protocolVersion);
        var buffer = Unpooled.buffer();
        try {
            codec.tryEncode(codec.createHelper(), buffer, packet);
            byte[] result = new byte[buffer.readableBytes()];
            buffer.readBytes(result);
            return result;
        } finally {
            buffer.release();
        }
    }

    /**
     * Creates the version-specific encoder with empty protocol definitions
     * because entity-action mapping needs no item, block, or recipe payloads.
     */
    private static PacketEncoder encoder(int protocolVersion) {
        var data = new ProtocolData(List.of(), List.of(), List.of(), List.of(), List.of(), mock(RecipeTable.class));
        return switch (protocolVersion) {
            case 766 -> new PacketEncoder_v766_NetEase(data);
            case 818 -> new PacketEncoder_v818(data);
            case 2225 -> new PacketEncoder_v2225(data);
            default -> throw new IllegalArgumentException("Unsupported test protocol: " + protocolVersion);
        };
    }

    /**
     * Selects the checked-in Bedrock codec matching the wire version under test.
     */
    private static BedrockCodec codec(int protocolVersion) {
        return switch (protocolVersion) {
            case 766 -> Bedrock_v766_NetEase.CODEC;
            case 818 -> Bedrock_v818.CODEC;
            case 2225 -> Bedrock_v2225.CODEC;
            default -> throw new IllegalArgumentException("Unsupported test protocol: " + protocolVersion);
        };
    }
}
