package org.allaymc.server.network.protocol.v766;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.utils.DyeColor;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.component.animal.TameableAnimalData;
import org.allaymc.server.network.protocol.ProtocolData;
import org.allaymc.testutils.AllayTestExtension;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityDataTypes;
import org.cloudburstmc.protocol.bedrock.data.entity.EntityFlag;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code PacketEncoderTameableMetadataTest} verifies collar metadata across tame state changes.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderTameableMetadataTest {

    /**
     * Publishes collar color only for a tamed Wolf and preserves its selected dye ordinal.
     * Untamed pets must not expose collar metadata to Bedrock clients.
     */
    @Test
    void collarColorIsEncodedOnlyForTamedPets() {
        var dimension = mock(Dimension.class);
        when(dimension.getPlayers()).thenReturn(Set.of());
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var wolf = EntityTypes.WOLF.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(wolf).getFlag(EntityFlag.TAMED));

        TameableAnimalData.setOwner(wolf, UUID.randomUUID());
        TameableAnimalData.setCollarColor(wolf, DyeColor.BLUE);
        var metadata = encoder.encodeEntityMetadata(wolf);

        assertTrue(metadata.getFlag(EntityFlag.TAMED));
        assertEquals((byte) DyeColor.BLUE.ordinal(), metadata.get(EntityDataTypes.COLOR));
    }

    /**
     * Encodes a tamed Wolf while it has a food-holder target. Bedrock's tempted
     * flag must reflect the same memory that drives its follow behavior.
     */
    @Test
    void wolfTemptationMemorySetsClientFlag() {
        var dimension = mock(Dimension.class);
        when(dimension.getPlayers()).thenReturn(Set.of());
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        var wolf = EntityTypes.WOLF.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var intelligent = (org.allaymc.api.entity.interfaces.EntityIntelligent) wolf;
        TameableAnimalData.setOwner(wolf, UUID.randomUUID());
        intelligent.getMemoryStorage().put(MemoryTypes.NEAREST_FEEDING_PLAYER, 42L);
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertTrue(encoder.encodeEntityMetadata(wolf).getFlag(EntityFlag.TEMPTED));
    }
}
