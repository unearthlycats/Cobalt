package org.allaymc.server.network.protocol.v2225;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.action.EntityAction;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.server.entity.action.SwingArmAction;
import org.allaymc.server.network.protocol.ProtocolData;
import org.allaymc.server.network.protocol.v2193.PacketEncoder_v2193;
import org.cloudburstmc.protocol.bedrock.data.definitions.DimensionDefinition;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacket;
import org.cloudburstmc.protocol.bedrock.packet.DimensionDataPacket;

import java.util.Collection;

/**
 * {@code PacketEncoder_v2225} adds the Bedrock 1.26.60 dimension cloud fields
 * while retaining inherited packet mappings. Its dimension encoder preserves
 * the metadata produced by v2193 and supplies the cloud visibility and height
 * required by the v2225 serializer.
 *
 * <p>
 * Each definition keeps its existing identifier, height bounds, generator,
 * dimension type, pack identity, and default biome. The exact Nether and End
 * identifiers disable clouds at height zero; all other dimensions, including
 * custom dimensions, enable them at block-coordinate height 192. This mapping
 * changes only the new version-specific fields, so existing dimension
 * configuration remains intact.
 *
 * <p>
 * Hand-bearing player swings are also echoed to the controlling v2225 client
 * so its first-person arm can render the received swing. Older encoders retain
 * their existing self-echo suppression, and other entity actions keep their
 * inherited routing.
 */
public class PacketEncoder_v2225 extends PacketEncoder_v2193 {

    /**
     * Cloud-layer Y coordinate in blocks for dimensions that render clouds.
     */
    private static final int OVERWORLD_CLOUD_HEIGHT = 192;

    /**
     * Creates the v2225 encoder using its protocol's prepared data bundle. The
     * inherited encoder builds dimension lookups from that same bundle, so
     * callers must not pass data initialized for a different protocol version.
     */
    public PacketEncoder_v2225(ProtocolData data) {
        super(data);
    }

    /**
     * Encodes entity actions with v2225 first-person swing recovery. A
     * self-directed hand-bearing player swing is echoed so the receiving client
     * can show the first-person animation reported missing for empty-hand
     * attacks; all other actions retain the inherited rules.
     *
     * <p>
     * Only this protocol version overrides the shared self-echo suppression.
     * The original hand and runtime identity remain in the packet, while generic
     * swings, other actions, and all older protocol versions continue through
     * their existing encoders.
     */
    @Override
    public Collection<BedrockPacket> encodeEntityAction(Entity entity, EntityAction action, boolean self) {
        if (self && entity instanceof EntityPlayer && action instanceof SwingArmAction) {
            return super.encodeEntityAction(entity, action, false);
        }
        return super.encodeEntityAction(entity, action, self);
    }

    /**
     * Returns inherited dimension data with protocol v2225 cloud settings
     * applied to each definition. The method retains order and rebuilds entries
     * from all existing v2193 fields, adding only cloud height and visibility.
     * Nether and End use height zero with clouds disabled; every other
     * identifier, including custom dimensions, receives height 192 with clouds
     * enabled. This preserves biome, bounds, generator, type, and pack identity
     * while supplying the fields consumed by the v2225 serializer.
     */
    @Override
    public DimensionDataPacket encodeDimensionData() {
        var packet = super.encodeDimensionData();
        packet.getDefinitions().replaceAll(PacketEncoder_v2225::withCloudSettings);
        return packet;
    }

    /**
     * Creates a replacement definition with the same identifier, bounds,
     * generator, dimension type, pack identity, and default biome, plus cloud
     * fields selected for protocol v2225. Only the exact Nether and End
     * identifiers disable clouds at height zero; every other identifier,
     * including custom dimensions, enables clouds at height
     * {@code OVERWORLD_CLOUD_HEIGHT}. Retaining inherited metadata prevents the
     * new serializer fields from changing existing server dimension configuration
     * for connected clients.
     */
    static DimensionDefinition withCloudSettings(DimensionDefinition definition) {
        boolean renderClouds = !"minecraft:nether".equals(definition.id())
                && !"minecraft:the_end".equals(definition.id());
        return new DimensionDefinition(
                definition.id(),
                definition.maximumHeight(),
                definition.minimumHeight(),
                definition.generatorType(),
                definition.dimensionType(),
                definition.packId(),
                definition.defaultBiome(),
                renderClouds ? OVERWORLD_CLOUD_HEIGHT : 0,
                renderClouds
        );
    }
}
