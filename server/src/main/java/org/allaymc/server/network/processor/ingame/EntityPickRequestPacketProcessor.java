package org.allaymc.server.network.processor.ingame;

import lombok.extern.slf4j.Slf4j;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.player.Player;
import org.allaymc.server.network.processor.PacketProcessor;
import org.cloudburstmc.protocol.bedrock.packet.BedrockPacketType;
import org.cloudburstmc.protocol.bedrock.packet.EntityPickRequestPacket;
import org.cloudburstmc.protocol.bedrock.packet.PacketSignal;

/**
 * {@code EntityPickRequestPacketProcessor} validates a creative player's request to pick an existing entity from the
 * player's current dimension. It defers membership lookup to synchronous packet handling so the entity manager is
 * read in the world-ticking context rather than concurrently on the network receive thread.
 *
 * <p>
 * {@code ProtocolSession} queues {@code UNHANDLED} packets to the owning world's synchronous queue and preserves
 * their receive tick; when the player has no world, the session invokes the synchronous hook directly.
 * {@code handleSync} checks {@code getWorld()} before reading {@code EntityManager}, and stale IDs are logged with
 * their requested value without changing inventory state. Valid requests are consumed, but item conversion remains
 * unimplemented.
 *
 * @author IWareQ
 */
@Slf4j
public class EntityPickRequestPacketProcessor extends PacketProcessor<EntityPickRequestPacket> {
    /**
     * Defers entity-pick validation until the protocol session invokes synchronous handling. Entity-manager
     * membership is owned by world ticking, so this receive-thread hook must not look up the requested runtime ID.
     *
     * @return {@code UNHANDLED} so the protocol session queues the request for synchronous processing
     */
    @Override
    public PacketSignal handleAsync(Player player, EntityPickRequestPacket packet, long receiveTime) {
        return PacketSignal.UNHANDLED;
    }

    /**
     * Checks creative mode and current-dimension membership before consuming an entity-pick request. Missing runtime
     * IDs are logged and leave the player's inventory unchanged; valid requests are consumed without creating an item.
     * Players without a controlled entity or world are rejected before membership lookup because their packet cannot
     * run on a world thread.
     */
    @Override
    public void handleSync(Player player, EntityPickRequestPacket packet, long receiveTime) {
        var runtimeEntityId = packet.getRuntimeEntityId();
        var entity = player.getControlledEntity();
        if (entity == null) {
            log.warn("Player {} tried to pick entity runtime ID {} without a controlled entity",
                    player.getOriginName(), runtimeEntityId);
            return;
        }

        if (entity.getGameMode() != GameMode.CREATIVE) {
            log.warn("Player {} tried to pick entity runtime ID {} in a non-creative gamemode",
                    player.getOriginName(), runtimeEntityId);
            return;
        }

        if (entity.getWorld() == null) {
            log.warn("Player {} tried to pick entity runtime ID {} without a loaded world",
                    player.getOriginName(), runtimeEntityId);
            return;
        }

        var dimension = entity.getDimension();
        var pickedEntity = dimension.getEntityManager().getEntity(runtimeEntityId);
        if (pickedEntity == null) {
            log.warn("Player {} tried to pick missing entity runtime ID {}", player.getOriginName(), runtimeEntityId);
            return;
        }

        // TODO: Add an entity-to-item conversion honoring isWithData, then
        // place the resulting item in the creative player's hand after target
        // validation.
    }

    /**
     * Returns the entity pick request packet type handled by this processor.
     */
    @Override
    public BedrockPacketType getPacketType() {
        return BedrockPacketType.ENTITY_PICK_REQUEST;
    }
}
