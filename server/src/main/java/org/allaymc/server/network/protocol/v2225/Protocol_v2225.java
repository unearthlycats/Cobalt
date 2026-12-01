package org.allaymc.server.network.protocol.v2225;

import org.allaymc.server.network.protocol.ClientVariant;
import org.allaymc.server.network.protocol.PacketEncoder;
import org.allaymc.server.network.protocol.ProtocolData;
import org.allaymc.server.network.protocol.v2193.Protocol_v2193;
import org.cloudburstmc.protocol.bedrock.codec.BedrockCodec;
import org.cloudburstmc.protocol.bedrock.codec.v2225.Bedrock_v2225;

/**
 * {@code Protocol_v2225} registers the Bedrock 1.26.60 international wire codec
 * in the existing protocol inheritance chain. It inherits v2193 packet handling
 * and data registration, then selects the v2225 encoder so only the
 * version-specific dimension fields require new server-side handling.
 */
public class Protocol_v2225 extends Protocol_v2193 {
    /**
     * Creates an uninitialized international protocol using
     * {@code Bedrock_v2225.CODEC}. The constructor records its identity without
     * preparing payloads or processors, which initialization builds after
     * construction is complete.
     */
    public Protocol_v2225() {
        this(Bedrock_v2225.CODEC, ClientVariant.INTERNATIONAL);
    }

    /**
     * Creates an uninitialized instance retaining the supplied codec and client
     * distribution. Subclasses may reuse this implementation with their own
     * identity; runtime data is built only by the later initialization call.
     */
    protected Protocol_v2225(BedrockCodec codec, ClientVariant variant) {
        super(codec, variant);
    }

    /**
     * Creates a {@code PacketEncoder_v2225} using the protocol's exact data
     * bundle. Initialization supplies the bundle prepared for this codec, so a
     * caller must not substitute data initialized for another protocol version.
     */
    @Override
    protected PacketEncoder createEncoder(ProtocolData data) {
        return new PacketEncoder_v2225(data);
    }
}
