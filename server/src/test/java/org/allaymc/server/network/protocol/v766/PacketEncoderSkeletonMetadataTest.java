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
 * {@code PacketEncoderSkeletonMetadataTest} verifies the Bedrock bow-use and ranged-facing flags follow Skeleton
 * charge memory, and that movement retains continuous head yaw across signed boundaries. It also protects Wither
 * Skeletons from inheriting the bow-specific presentation.
 */
@ExtendWith(AllayTestExtension.class)
class PacketEncoderSkeletonMetadataTest {

    /**
     * Encodes a Skeleton before, during, and after bow charge. Both client flags must track the memory used by the
     * ranged executor, allowing the client to render the draw and aim phase before arrow release.
     */
    @Test
    void bowFlagsTrackSkeletonChargeMemory() {
        var dimension = dimension();
        var skeleton = EntityTypes.SKELETON.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var intelligent = (EntityIntelligent) skeleton;
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.USING_ITEM));
        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.FACING_TARGET_TO_RANGE_ATTACK));

        intelligent.getMemoryStorage().put(MemoryTypes.SKELETON_DRAWING_BOW, true);
        assertTrue(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.USING_ITEM));
        assertTrue(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.FACING_TARGET_TO_RANGE_ATTACK));

        intelligent.getMemoryStorage().put(MemoryTypes.SKELETON_DRAWING_BOW, false);
        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.USING_ITEM));
        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.FACING_TARGET_TO_RANGE_ATTACK));
    }

    /**
     * Encodes a Wither Skeleton with the shared bow memory set and verifies it still receives no bow-use flag.
     * The melee species must not display an animation intended for bow-equipped Skeleton variants.
     */
    @Test
    void witherSkeletonDoesNotUseBowMetadata() {
        var dimension = dimension();
        var skeleton = EntityTypes.WITHER_SKELETON.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        ((EntityIntelligent) skeleton).getMemoryStorage().put(MemoryTypes.SKELETON_DRAWING_BOW, true);
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.USING_ITEM));
        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.FACING_TARGET_TO_RANGE_ATTACK));
    }

    /**
     * Encodes an explicitly empty bow memory as the idle state, avoiding Boolean unboxing of nullable AI memory.
     * This preserves spawn metadata even when an extension clears the optional state with a null value.
     */
    @Test
    void nullBowMemoryEncodesAsIdle() {
        var dimension = dimension();
        var skeleton = EntityTypes.SKELETON.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        ((EntityIntelligent) skeleton).getMemoryStorage().put(MemoryTypes.SKELETON_DRAWING_BOW, null);
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.USING_ITEM));
        assertFalse(encoder.encodeEntityMetadata(skeleton).getFlag(EntityFlag.FACING_TARGET_TO_RANGE_ATTACK));
    }

    /**
     * Encodes a Skeleton head angle just beyond the signed boundary as movement. The packet must retain the continuous
     * value, because replacing 181 degrees with negative 179 degrees would expose an almost full-turn delta.
     */
    @Test
    void movementPacketPreservesContinuousHeadYawAcrossBoundary() {
        var skeleton = EntityTypes.SKELETON.createEntity(
                EntityInitInfo.builder().dimension(dimension()).build()
        );
        ((EntityHeadYawComponent) skeleton).setHeadYaw(181.0);
        var encoder = new PacketEncoder_v766(mock(ProtocolData.class));

        var packet = assertInstanceOf(
                MoveEntityAbsolutePacket.class,
                encoder.encodeEntityLocation(skeleton, skeleton.getLocation(), false, false)
        );

        assertEquals(181.0, packet.getRotation().getZ(), 0.001);
    }

    /**
     * Creates a dimension mock with air blocks for entity blueprint and metadata initialization.
     */
    private static Dimension dimension() {
        var dimension = mock(Dimension.class);
        when(dimension.getBlockState(any(Vector3dc.class))).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt()))
                .thenReturn(BlockTypes.AIR.getDefaultState());
        return dimension;
    }
}
