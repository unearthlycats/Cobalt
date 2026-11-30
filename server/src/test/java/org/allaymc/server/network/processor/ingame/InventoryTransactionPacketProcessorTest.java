package org.allaymc.server.network.processor.ingame;

import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.event.player.PlayerInteractEvent;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.player.Player;
import org.allaymc.api.server.Server;
import org.allaymc.api.world.Dimension;
import org.allaymc.testutils.AllayTestExtension;
import org.cloudburstmc.protocol.bedrock.data.inventory.transaction.InventoryTransactionType;
import org.cloudburstmc.protocol.bedrock.packet.InventoryTransactionPacket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

/**
 * {@code InventoryTransactionPacketProcessorTest} checks sustained air-use selection and unified interaction
 * cancellation. Its cases ensure rejected clicks skip item callbacks while the server still sends the normal hand
 * synchronization after processing.
 *
 * @author Miroshka000
 */
@ExtendWith(AllayTestExtension.class)
class InventoryTransactionPacketProcessorTest {

    /**
     * Supplies an item that reports sustained air-use support for the entity.
     * The shared helper must return handled and activate the entity's use state.
     */
    @Test
    void shouldStartUsableItemThroughSharedAirUsePath() {
        var player = mock(EntityPlayer.class);
        var itemStack = mock(ItemStack.class);
        when(itemStack.canUseItemInAir(player)).thenReturn(true);

        assertTrue(new InventoryTransactionPacketProcessor().tryStartUsingItemInAir(player, itemStack));

        verify(player).setUsingItemInAir(true);
    }

    /**
     * Supplies an item with the default unsupported air-use response.
     * The helper must return unhandled and leave the entity's sustained-use flag
     * untouched for the caller's fallback decision.
     */
    @Test
    void shouldIgnoreItemsWithoutAirUseBehavior() {
        var player = mock(EntityPlayer.class);
        var itemStack = mock(ItemStack.class);

        assertFalse(new InventoryTransactionPacketProcessor().tryStartUsingItemInAir(player, itemStack));

        verify(player, never()).setUsingItemInAir(true);
    }

    /**
     * Cancels a right-click air transaction through the unified event. No item-use callback or sustained-use state
     * may begin, while the normal final inventory notification still repairs the client's hand view.
     */
    @Test
    void shouldAbortAirItemUseWhenUnifiedInteractionIsCancelled() {
        var networkPlayer = mock(Player.class);
        var entity = mock(EntityPlayer.class);
        var itemStack = mock(ItemStack.class);
        var location = mock(Location3dc.class);
        var dimension = mock(Dimension.class);
        when(networkPlayer.getControlledEntity()).thenReturn(entity);
        when(entity.getItemInHand()).thenReturn(itemStack);
        when(entity.getLocation()).thenReturn(location);
        when(location.dimension()).thenReturn(dimension);

        var packet = new InventoryTransactionPacket();
        packet.setTransactionType(InventoryTransactionType.ITEM_USE);
        packet.setActionType(InventoryTransactionPacketProcessor.ITEM_USE_CLICK_AIR);

        Consumer<PlayerInteractEvent> listener = event -> {
            assertEquals(PlayerInteractEvent.Action.RIGHT_CLICK_AIR, event.getAction());
            event.cancel();
        };
        var eventBus = Server.getInstance().getEventBus();
        eventBus.registerListenerFor(PlayerInteractEvent.class, listener);
        try {
            new InventoryTransactionPacketProcessor().handleSync(networkPlayer, packet, 0);
        } finally {
            eventBus.unregisterListenerFor(PlayerInteractEvent.class, listener);
        }

        verify(itemStack, never()).canUseItemInAir(entity);
        verify(itemStack, never()).rightClickItemInAir(entity);
        verify(entity, never()).setUsingItemInAir(true);
        verify(entity).notifyItemInHandChange();
    }
}
