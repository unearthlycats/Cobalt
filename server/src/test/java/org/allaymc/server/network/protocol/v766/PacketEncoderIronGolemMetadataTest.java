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
 * {@code PacketEncoderIronGolemMetadataTest} verifies the Bedrock delayed-attack flag follows the Iron Golem's
 * windup memory. It protects the client-visible raised-arm phase from becoming disconnected from combat state.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderIronGolemMetadataTest {

    /**
     * Encodes a registered Iron Golem before, during, and after the executor's windup. The delayed-attack flag must
     * match the memory that the golem attack behavior changes.
     */
    @Test
    void delayedAttackFlagTracksWindupMemory() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var entity = EntityTypes.IRON_GOLEM.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var intelligent = (EntityIntelligent) entity;
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.DELAYED_ATTACK));

        intelligent.getMemoryStorage().put(MemoryTypes.IRON_GOLEM_ATTACKING, true);
        assertTrue(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.DELAYED_ATTACK));

        intelligent.getMemoryStorage().put(MemoryTypes.IRON_GOLEM_ATTACKING, false);
        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.DELAYED_ATTACK));
    }
}
