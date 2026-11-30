package org.allaymc.api.eventbus.event.player;

import lombok.Getter;
import org.allaymc.api.annotation.CallerThread;
import org.allaymc.api.annotation.ThreadType;
import org.allaymc.api.block.data.BlockFace;
import org.allaymc.api.block.dto.Block;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.event.CancellableEvent;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.type.ItemTypes;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3fc;

import java.util.Objects;

/**
 * {@code PlayerInteractEvent} describes a player's input or physical interaction
 * before the server applies its effect. It supplies one cancellable context for
 * block clicks, air clicks, and physical block triggers.
 *
 * <p>
 * The event is dispatched by the world-thread caller before the corresponding server
 * callback. Listeners receive the selected hand stack by reference; a null,
 * zero-count, or air stack is represented by a newly created air stack instead.
 * Block clicks retain their target, clicked face, and packet-provided hit offset,
 * while physical triggers retain their block without inventing click data.
 *
 * <p>
 * Air actions always expose null block, face, and click position; physical actions
 * expose a block but no clicked face. The server dispatches existing specialized
 * events only after this gate accepts an interaction, so cancellation prevents the
 * underlying action without replacing specialized event contracts. The caller
 * observes cancellation when dispatch returns; asynchronous listeners are neither
 * awaited nor synchronized by this event.
 *
 * @author UnearthlyCatS
 */
@Getter
@CallerThread(ThreadType.WORLD)
public class PlayerInteractEvent extends PlayerEvent implements CancellableEvent {

    /**
     * {@code action} identifies the player's button input or a physical block trigger.
     */
    protected final Action action;
    /**
     * {@code item} retains the selected mutable stack, or an {@code AIR} stack when
     * the hand is empty.
     */
    protected final ItemStack item;
    /**
     * Target block for block-click and physical actions; air actions store {@code null}.
     */
    @Nullable
    protected final Block block;
    /**
     * Clicked face for block clicks; air and physical actions store {@code null}.
     */
    @Nullable
    protected final BlockFace blockFace;
    /**
     * Packet-provided fractional click offset, when available.
     */
    @Nullable
    protected final Vector3fc clickPosition;

    /**
     * Creates an interaction event from the current input and hand state. A null,
     * zero-count, or air stack becomes a newly created {@code AIR} stack; other
     * reference-valued context is retained without copying or dispatching.
     *
     * @param player player associated with the attempted interaction
     * @param action interaction kind that determines which contextual values apply
     * @param item selected hand stack, which may be {@code null} or empty
     * @param block target block for block-click and physical actions, otherwise {@code null}
     * @param blockFace clicked face for block clicks, otherwise {@code null}
     * @param clickPosition fractional click offset when supplied by the input packet
     * @throws NullPointerException if {@code action} is {@code null} or a block action
     *                              has no target block
     */
    public PlayerInteractEvent(
            EntityPlayer player,
            Action action,
            @Nullable ItemStack item,
            @Nullable Block block,
            @Nullable BlockFace blockFace,
            @Nullable Vector3fc clickPosition
    ) {
        super(player);
        this.action = Objects.requireNonNull(action, "action");
        this.item = item == null || item.isEmptyOrAir() ? ItemTypes.AIR.createItemStack() : item;
        if (action == Action.LEFT_CLICK_AIR || action == Action.RIGHT_CLICK_AIR) {
            this.block = null;
            this.blockFace = null;
            this.clickPosition = null;
        } else {
            this.block = Objects.requireNonNull(block, "block");
            this.blockFace = action == Action.PHYSICAL ? null : blockFace;
            this.clickPosition = action == Action.PHYSICAL ? null : clickPosition;
        }
    }

    /**
     * {@code Action} distinguishes the five supported player interaction inputs and physical triggers.
     */
    public enum Action {
        /**
         * Left-button interaction with a block.
         */
        LEFT_CLICK_BLOCK,
        /**
         * Right-button interaction with a block.
         */
        RIGHT_CLICK_BLOCK,
        /**
         * Left-button interaction with empty space.
         */
        LEFT_CLICK_AIR,
        /**
         * Right-button interaction with empty space.
         */
        RIGHT_CLICK_AIR,
        /**
         * Physical contact that activates a block without a button click.
         */
        PHYSICAL
    }
}
