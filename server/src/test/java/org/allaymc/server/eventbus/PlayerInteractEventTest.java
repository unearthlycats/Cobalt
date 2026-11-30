package org.allaymc.server.eventbus;

import org.allaymc.api.block.data.BlockFace;
import org.allaymc.api.block.dto.Block;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockType;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.event.player.PlayerInteractEvent;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.math.position.Position3ic;
import org.allaymc.api.player.Player;
import org.allaymc.api.server.Server;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.block.component.BlockBaseComponentImpl;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * {@code PlayerInteractEventTest} verifies the shared interaction context and physical-trigger cancellation path.
 * The tests ensure empty hands remain representable and cancelled player triggers restore client-visible block state.
 */
@ExtendWith(AllayTestExtension.class)
class PlayerInteractEventTest {

    /**
     * Creates an air-click event with an empty hand and irrelevant block arguments. The event must supply an AIR
     * stack, clear block-only context, and retain the normal cancellable-event contract.
     */
    @Test
    void airActionNormalizesEmptyItemAndDropsBlockContext() {
        var player = mock(EntityPlayer.class);
        var block = mock(Block.class);
        var event = new PlayerInteractEvent(
                player,
                PlayerInteractEvent.Action.RIGHT_CLICK_AIR,
                null,
                block,
                BlockFace.UP,
                new Vector3f()
        );

        assertSame(player, event.getPlayer());
        assertEquals(ItemTypes.AIR, event.getItem().getItemType());
        assertEquals(0, event.getItem().getCount());
        assertNull(event.getBlock());
        assertNull(event.getBlockFace());
        assertNull(event.getClickPosition());
        assertFalse(event.isCancelled());
        event.cancel();
        assertTrue(event.isCancelled());
    }

    /**
     * Cancels a physical event raised by the shared block helper. The helper must suppress activation and send the
     * unchanged block snapshot to the attached player controller before returning.
     */
    @Test
    void cancelledPhysicalInteractionResendsBlockState() {
        var playerEntity = mock(EntityPlayer.class);
        var controller = mock(Player.class);
        var item = mock(ItemStack.class);
        var block = mock(Block.class);
        var dimension = mock(Dimension.class);
        var state = mock(BlockState.class);
        var waterState = mock(BlockState.class);
        var position = mock(Position3ic.class);
        when(item.isEmptyOrAir()).thenReturn(false);
        when(playerEntity.getItemInHand()).thenReturn(item);
        when(playerEntity.getController()).thenReturn(controller);
        when(block.getPosition()).thenReturn(position);
        when(block.getDimension()).thenReturn(dimension);
        when(dimension.getBlockState(position, 0)).thenReturn(state);
        when(dimension.getBlockState(position, 1)).thenReturn(waterState);

        var capturedEvent = new AtomicReference<PlayerInteractEvent>();
        Consumer<PlayerInteractEvent> listener = event -> {
            capturedEvent.set(event);
            event.cancel();
        };
        var eventBus = Server.getInstance().getEventBus();
        eventBus.registerListenerFor(PlayerInteractEvent.class, listener);
        try {
            assertFalse(new TestBlockBehavior().allow(block, playerEntity));
        } finally {
            eventBus.unregisterListenerFor(PlayerInteractEvent.class, listener);
        }

        assertEquals(PlayerInteractEvent.Action.PHYSICAL, capturedEvent.get().getAction());
        assertSame(playerEntity, capturedEvent.get().getPlayer());
        assertSame(item, capturedEvent.get().getItem());
        assertSame(block, capturedEvent.get().getBlock());
        assertNull(capturedEvent.get().getBlockFace());
        assertNull(capturedEvent.get().getClickPosition());
        verify(controller).viewBlockUpdate(position, 0, state);
        verify(controller).viewBlockUpdate(position, 1, waterState);
    }

    /**
     * Exposes the protected physical-interaction gate without invoking unrelated block lifecycle behavior.
     */
    private static final class TestBlockBehavior extends BlockBaseComponentImpl {

        /**
         * Creates the minimal block behavior used by the physical-event test.
         */
        private TestBlockBehavior() {
            super(mock(BlockType.class));
        }

        /**
         * Forwards one contact to the production gate so the test observes its cancellation result.
         */
        private boolean allow(Block block, EntityPlayer entity) {
            return allowPlayerPhysicalInteraction(block, entity);
        }
    }
}
