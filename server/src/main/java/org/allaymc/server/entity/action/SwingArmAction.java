package org.allaymc.server.entity.action;

import org.allaymc.api.entity.action.EntityAction;
import org.cloudburstmc.protocol.bedrock.data.inventory.HandSlot;

import java.util.Objects;

/**
 * {@code SwingArmAction} carries the hand selected for a player arm swing
 * through entity viewer broadcasts. The v2225 encoder writes this hand into
 * the added AnimatePacket field, while older protocol serializers retain their
 * previous wire shape and ignore it.
 *
 * @param hand hand selected by the originating client swing
 */
public record SwingArmAction(HandSlot hand) implements EntityAction {
    /**
     * Creates a swing action with a nonnull hand selection.
     *
     * @param hand hand selected by the originating client swing
     * @throws NullPointerException if {@code hand} is {@code null}
     */
    public SwingArmAction {
        Objects.requireNonNull(hand, "hand");
    }
}
