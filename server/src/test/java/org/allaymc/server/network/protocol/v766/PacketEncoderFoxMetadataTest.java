package org.allaymc.server.network.protocol.v766;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.network.protocol.ProtocolData;
import org.allaymc.testutils.AllayTestExtension;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.cloudburstmc.protocol.bedrock.packet.MoveEntityAbsolutePacket;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code PacketEncoderFoxMetadataTest} verifies Fox pose metadata and head yaw in Bedrock packets. The checks cover
 * stock animation-state flags and ensure remote movement carries independent head rotation instead of body yaw.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderFoxMetadataTest {

    /**
     * Encodes a registered Fox while idle, stalking, and interested. Both
     * client flags must match the memories that select the stock Fox animation states.
     */
    @Test
    void stalkingFlagTracksFoxBehaviorMemory() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var entity = EntityTypes.FOX.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var intelligent = (EntityIntelligent) entity;
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.STALKING));
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.INTERESTED));

        intelligent.getMemoryStorage().put(MemoryTypes.FOX_STALKING, true);
        assertTrue(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.STALKING));
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.INTERESTED));

        intelligent.getMemoryStorage().put(MemoryTypes.FOX_INTERESTED, true);
        assertTrue(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.INTERESTED));

        intelligent.getMemoryStorage().put(MemoryTypes.FOX_STALKING, false);
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.STALKING));
        intelligent.getMemoryStorage().put(MemoryTypes.FOX_INTERESTED, false);
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.INTERESTED));
    }

    /**
     * Encodes a Fox whose head and body yaws differ. The remote movement packet must preserve head yaw in its dedicated
     * rotation component so the client can turn the head independently of body movement.
     */
    @Test
    void movementPacketCarriesIndependentFoxHeadYaw() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var entity = EntityTypes.FOX.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        ((EntityHeadYawComponent) entity).setHeadYaw(37.0);
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        var packet = assertInstanceOf(
                MoveEntityAbsolutePacket.class,
                encoder.encodeEntityLocation(entity, entity.getLocation(), false, false)
        );
        assertEquals(entity.getLocation().pitch(), packet.getRotation().getX(), 0.0);
        assertEquals(entity.getLocation().yaw(), packet.getRotation().getY(), 0.0);
        assertEquals(37.0, packet.getRotation().getZ(), 0.0);
    }
}
