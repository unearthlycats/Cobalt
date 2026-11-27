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
 * {@code PacketEncoderEndermanMetadataTest} verifies the Bedrock angry flag against a registered Enderman's target
 * memory. The test protects spawn and state-update metadata from diverging from the server-side pursuit state.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderEndermanMetadataTest {

    /**
     * Encodes an Enderman as calm without target memory and angry after a target is selected.
     * This exercises the registered entity blueprint and the concrete v766 metadata encoder together.
     */
    @Test
    void angryFlagTracksAttackTargetMemory() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var entity = EntityTypes.ENDERMAN.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var intelligent = (EntityIntelligent) entity;
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.ANGRY));

        intelligent.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, 41L);

        assertTrue(encoder.encodeEntityMetadata(entity).getFlag(EntityFlag.ANGRY));
    }
}
