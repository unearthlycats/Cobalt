package org.allaymc.server.network.processor.ingame;

import org.allaymc.api.block.data.BlockFace;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.event.player.PlayerInteractEvent;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.player.ClientPlayMode;
import org.allaymc.api.player.InputInteractionModel;
import org.allaymc.api.player.InputMode;
import org.allaymc.api.player.Player;
import org.allaymc.api.server.Server;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.player.AllayPlayer;
import org.allaymc.testutils.AllayTestExtension;
import org.cloudburstmc.protocol.bedrock.packet.PlayerAuthInputPacket;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code PlayerAuthInputPacketProcessorTest} checks input-mode sentinel handling and block-break interaction recovery.
 * Focused processor calls verify that ignored protocol values preserve state and cancelled or mismatched predictions
 * restore authoritative block data.
 */
@ExtendWith(AllayTestExtension.class)
class PlayerAuthInputPacketProcessorTest {

    /**
     * Supplies {@code COUNT} for input mode and interaction model while play mode
     * remains unchanged. The converter must preserve existing observations and
     * avoid every corresponding player setter.
     */
    @Test
    void shouldIgnoreProtocolInputCountMarkers() {
        var player = mock(AllayPlayer.class);
        when(player.getInputMode()).thenReturn(InputMode.MOUSE);
        when(player.getPlayMode()).thenReturn(ClientPlayMode.NORMAL);
        when(player.getInputInteractionModel()).thenReturn(InputInteractionModel.CLASSIC);
        var packet = new PlayerAuthInputPacket();
        packet.setInputMode(org.cloudburstmc.protocol.bedrock.data.InputMode.COUNT);
        packet.setPlayMode(org.cloudburstmc.protocol.bedrock.data.ClientPlayMode.NORMAL);
        packet.setInputInteractionModel(org.cloudburstmc.protocol.bedrock.data.InputInteractionModel.COUNT);

        new TestProcessor().update(player, packet);

        verify(player, never()).setInputMode(any(InputMode.class));
        verify(player, never()).setPlayMode(any(ClientPlayMode.class));
        verify(player, never()).setInputInteractionModel(any(InputInteractionModel.class));
    }

    /**
     * Completes a client prediction for a position that has no admitted break start. Both authoritative block layers
     * must be resent while active break tracking remains unchanged.
     */
    @Test
    void shouldRestoreMismatchedPredictedDestroy() {
        var player = mock(Player.class);
        var entity = mock(EntityPlayer.class);
        var dimension = mock(Dimension.class);
        var blockState = mock(BlockState.class);
        var waterState = mock(BlockState.class);
        when(player.getControlledEntity()).thenReturn(entity);
        when(entity.getDimension()).thenReturn(dimension);
        when(dimension.getBlockState(1, 2, 3, 0)).thenReturn(blockState);
        when(dimension.getBlockState(1, 2, 3, 1)).thenReturn(waterState);
        var processor = new TestProcessor();

        processor.complete(player, 1, 2, 3);

        assertFalse(processor.isBreaking());
        verify(player).viewBlockUpdate(new Vector3i(1, 2, 3), 0, blockState);
        verify(player).viewBlockUpdate(new Vector3i(1, 2, 3), 1, waterState);
    }

    /**
     * Cancels a valid block-break start through the unified event. The processor must leave no active break and
     * restore both layers at the target and face-adjacent positions.
     */
    @Test
    void shouldAbortBlockBreakWhenUnifiedInteractionIsCancelled() {
        var player = mock(Player.class);
        var entity = mock(EntityPlayer.class);
        var dimension = mock(Dimension.class);
        var blockState = mock(BlockState.class);
        when(player.getControlledEntity()).thenReturn(entity);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getItemInHand()).thenReturn(mock(ItemStack.class));
        when(dimension.getBlockState(3, 4, 5)).thenReturn(blockState);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(blockState);

        var capturedEvent = new AtomicReference<PlayerInteractEvent>();
        Consumer<PlayerInteractEvent> listener = event -> {
            capturedEvent.set(event);
            event.cancel();
        };
        var eventBus = Server.getInstance().getEventBus();
        eventBus.registerListenerFor(PlayerInteractEvent.class, listener);
        var processor = new TestProcessor();
        try {
            processor.startBreak(player, 3, 4, 5, 1);
        } finally {
            eventBus.unregisterListenerFor(PlayerInteractEvent.class, listener);
        }

        assertEquals(PlayerInteractEvent.Action.LEFT_CLICK_BLOCK, capturedEvent.get().getAction());
        assertEquals(BlockFace.UP, capturedEvent.get().getBlockFace());
        assertFalse(processor.isBreaking());
        verify(player, times(4)).viewBlockUpdate(any(), anyInt(), eq(blockState));
    }

    /**
     * {@code TestProcessor} exposes input conversion and block-break recovery without dispatching full input packets.
     */
    private static final class TestProcessor extends PlayerAuthInputPacketProcessor {

        /**
         * Forwards control-mode conversion to the inherited processor for this test.
         */
        private void update(AllayPlayer player, PlayerAuthInputPacket packet) {
            super.updatePlayerInputState(player, packet);
        }

        /**
         * Forwards a predicted destroy so the test observes mismatch recovery.
         */
        private void complete(Player player, int x, int y, int z) {
            super.completeBreak(player, x, y, z);
        }

        /**
         * Starts a block break through the production interaction gate.
         */
        protected void startBreak(Player player, int x, int y, int z, int face) {
            super.startBreak(player, x, y, z, face);
        }

        /**
         * Returns whether the processor retained a tracked break after prediction handling.
         */
        private boolean isBreaking() {
            return super.isBreakingBlock();
        }
    }
}
