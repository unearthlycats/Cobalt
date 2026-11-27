package org.allaymc.server.network.protocol.v766;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.network.protocol.ProtocolData;
import org.allaymc.testutils.AllayTestExtension;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code PacketEncoderFoxMetadataTest} verifies the Bedrock stalking flag
 * follows the Fox's behavior memory through metadata encoding.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderFoxMetadataTest {

    /**
     * Encodes a registered Fox before, during, and after stalking. The client
     * flag must match the memory consumed by the Fox's pounce executor.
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

        intelligent.getMemoryStorage().put(MemoryTypes.FOX_STALKING, true);
        assertTrue(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.STALKING));

        intelligent.getMemoryStorage().put(MemoryTypes.FOX_STALKING, false);
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.STALKING));
    }
}
