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
 * {@code PacketEncoderGoatRamMetadataTest} verifies that Goat charge memory is
 * represented by Bedrock's ram-attack entity flag during spawn and state updates.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderGoatRamMetadataTest {

    /**
     * Encodes a registered Goat before, during, and after a charge. Its
     * client-visible ram flag must follow the executor-owned attack state.
     */
    @Test
    void ramAttackFlagTracksChargeMemory() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var entity = EntityTypes.GOAT.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var intelligent = (EntityIntelligent) entity;
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.RAM_ATTACK));

        intelligent.getMemoryStorage().put(MemoryTypes.GOAT_RAM_ATTACKING, true);
        assertTrue(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.RAM_ATTACK));

        intelligent.getMemoryStorage().put(MemoryTypes.GOAT_RAM_ATTACKING, false);
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.RAM_ATTACK));
    }
}
