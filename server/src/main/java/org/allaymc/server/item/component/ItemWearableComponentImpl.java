package org.allaymc.server.item.component;

import lombok.Getter;
import org.allaymc.api.block.property.enums.CauldronLiquid;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.EventHandler;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.component.ItemDyeableComponent;
import org.allaymc.api.item.component.ItemWearableComponent;
import org.allaymc.api.item.data.ArmorType;
import org.allaymc.api.world.sound.EquipItemSound;
import org.allaymc.server.item.component.event.CItemRightClickInAirEvent;
import org.allaymc.server.item.component.event.CItemUseOnBlockEvent;

import static org.allaymc.api.block.property.type.BlockPropertyTypes.CAULDRON_LIQUID;
import static org.allaymc.api.block.property.type.BlockPropertyTypes.FILL_LEVEL;

/**
 * {@code ItemWearableComponentImpl} handles armor-slot equipment for wearable item interactions. Its policies separate
 * whether an item can be worn from whether block use may be intercepted for wearing.
 *
 * <p>
 * Block-use events can precede ordinary block placement, so {@code wearOnBlockUse} lets placeable wearable items
 * decline that event and continue through their placement behavior. Dyeable items also leave filled-water-cauldron
 * clicks to block behavior. Air-use equipment transfers exactly one item to armor, returns the remainder to the
 * selected inventory slot, and only swaps an occupied armor slot when the held stack has one item.
 *
 * @author daoge_cmd
 */
public class ItemWearableComponentImpl implements ItemWearableComponent {

    /**
     * Configured armor equipment slot type.
     */
    @Getter
    protected final ArmorType armorType;
    /**
     * {@code wearWhenInteract} controls whether {@code equipArmor} transfers items.
     * A disabled value leaves inventories and equip sound unchanged when that helper
     * is invoked.
     */
    protected final boolean wearWhenInteract;
    /**
     * Whether a block-use event may equip this item before block placement is considered.
     */
    protected final boolean wearOnBlockUse;

    /**
     * Creates a wearable component with interaction-based equipment enabled.
     * The supplied armor type selects the armor-container slot used by later
     * equipment attempts; this component holds no mutable per-stack state.
     */
    public ItemWearableComponentImpl(ArmorType armorType) {
        this(armorType, true, true);
    }

    /**
     * Creates a wearable component with a caller-selected interaction policy.
     * The same policy controls both air equipment and block-use equipment, preserving the original constructor's
     * behavior for callers that do not distinguish those interaction paths.
     */
    public ItemWearableComponentImpl(ArmorType armorType, boolean wearWhenInteract) {
        this(armorType, wearWhenInteract, wearWhenInteract);
    }

    /**
     * Creates a wearable component with separate air-equipment and block-use policies. Set {@code wearOnBlockUse} to
     * {@code false} for wearable items that must reach their normal block-placement handler when used on a block.
     *
     * @param armorType armor slot used for equipment
     * @param wearWhenInteract whether air and eligible block interactions can equip the item
     * @param wearOnBlockUse whether block use is consumed by equipment before placement
     */
    public ItemWearableComponentImpl(ArmorType armorType, boolean wearWhenInteract, boolean wearOnBlockUse) {
        this.armorType = armorType;
        this.wearWhenInteract = wearWhenInteract;
        this.wearOnBlockUse = wearOnBlockUse;
    }

    /**
     * Handles block use before the transaction attempts ordinary placement. Missing interaction data and water
     * cauldron dyeing remain unhandled; a disabled wear policy preserves the prior handled result, while
     * {@code wearOnBlockUse == false} explicitly lets placement continue.
     */
    @EventHandler
    protected void onUseItemOnBlock(CItemUseOnBlockEvent event) {
        var interactInfo = event.getInteractInfo();
        var dimension = event.getDimension();
        if (interactInfo == null) {
            return;
        }

        var itemStack = event.getItemStack();
        // A filled water cauldron handles dyeable-item color changes through
        // block interaction, so leave this event unhandled for that path.
        if (itemStack instanceof ItemDyeableComponent) {
            var clickedBlock = dimension.getBlockState(interactInfo.clickedBlockPos());
            if (clickedBlock.getBlockType() == BlockTypes.CAULDRON) {
                var fillLevel = clickedBlock.getPropertyValue(FILL_LEVEL);
                var liquid = clickedBlock.getPropertyValue(CAULDRON_LIQUID);
                if (fillLevel > 0 && liquid == CauldronLiquid.WATER) {
                    return;
                }
            }
        }

        if (!wearWhenInteract) {
            event.setCanBeUsed(true);
            return;
        }
        if (!wearOnBlockUse) {
            return;
        }

        equipArmor(interactInfo.player(), itemStack);
        event.setCanBeUsed(true);
    }

    /**
     * Attempts immediate air-use equipment for the player supplied by the item interaction event. The handler leaves
     * item consumption and inventory synchronization to the container operations performed by {@code equipArmor}.
     */
    @EventHandler
    protected void onRightClickItemInAir(CItemRightClickInAirEvent event) {
        equipArmor(event.getPlayer(), event.getItemStack());
    }

    /**
     * Equips one item and preserves the held stack's remainder through inventory container updates. An empty armor
     * slot accepts a one-count copy, while a larger held stack leaves a separately copied remainder in hand.
     *
     * <p>
     * An occupied armor slot is swapped into the hand only for a one-item held stack; a larger stack is left
     * unchanged because the hand cannot hold both the old armor and the remaining wearable items. Container setters
     * publish the resulting slot updates, and equip sound plays only after the armor assignment succeeds.
     */
    protected void equipArmor(EntityPlayer player, ItemStack itemStack) {
        if (!wearWhenInteract || itemStack.getCount() <= 0) {
            return;
        }

        int armorSlot = getArmorType().ordinal();
        var armorContainer = player.getContainer(ContainerTypes.ARMOR);
        var inventory = player.getContainer(ContainerTypes.INVENTORY);
        boolean armorSlotEmpty = armorContainer.isEmpty(armorSlot);
        if (!armorSlotEmpty && itemStack.getCount() != 1) {
            return;
        }

        var equippedItem = itemStack.copy(true);
        equippedItem.setCount(1);
        var remainder = itemStack.getCount() > 1 ? itemStack.copy(true) : null;
        if (remainder != null) {
            remainder.setCount(itemStack.getCount() - 1);
        }

        if (armorSlotEmpty) {
            if (remainder == null) {
                inventory.clearItemInHand();
            } else {
                inventory.setItemInHand(remainder);
            }
        } else {
            inventory.setItemInHand(armorContainer.getItemStack(armorSlot));
        }
        armorContainer.setItemStack(armorSlot, equippedItem);
        player.getDimension().addSound(player.getLocation(), new EquipItemSound(itemStack.getItemType()));
    }
}
