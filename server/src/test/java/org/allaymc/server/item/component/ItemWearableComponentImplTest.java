package org.allaymc.server.item.component;

import org.allaymc.api.block.data.BlockFace;
import org.allaymc.api.block.dto.PlayerInteractInfo;
import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.data.ArmorType;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.Vector3f;
import org.joml.Vector3i;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

/**
 * {@code ItemWearableComponentImplTest} verifies block-use routing and one-item equipment transfers. The tests protect
 * carved-pumpkin placement and ensure equipping a stack cannot duplicate or discard its remainder.
 */
@ExtendWith(AllayTestExtension.class)
class ItemWearableComponentImplTest {

    /**
     * Uses a carved pumpkin on a block and verifies the wearable handler leaves the interaction unhandled. The block
     * transaction can then proceed to placement and golem-structure detection.
     */
    @Test
    void carvedPumpkinBlockUseDoesNotInterceptPlacement() {
        var dimension = mock(Dimension.class);
        var player = mock(EntityPlayer.class);
        var position = new Vector3i(0, 64, 0);
        var item = ItemTypes.CARVED_PUMPKIN.createItemStack(1);
        var interactInfo = new PlayerInteractInfo(
                player,
                position,
                new Vector3f(0.5f, 0.5f, 0.5f),
                BlockFace.UP
        );

        assertFalse(item.useItemOnBlock(dimension, position, interactInfo));
    }

    /**
     * Air-using a full carved-pumpkin stack equips exactly one helmet and returns the other sixty-three items to hand.
     * Both resulting containers must expose their own stack counts after normal synchronization.
     */
    @Test
    void airUseEquipsOneItemAndPreservesStackRemainder() {
        var dimension = mock(Dimension.class);
        EntityPlayer player = (EntityPlayer) EntityTypes.PLAYER.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        ItemStack held = ItemTypes.CARVED_PUMPKIN.createItemStack(64);
        var inventory = player.getContainer(ContainerTypes.INVENTORY);
        var armor = player.getContainer(ContainerTypes.ARMOR);
        inventory.setItemInHand(held);

        held.rightClickItemInAir(player);

        assertEquals(63, inventory.getItemInHand().getCount());
        assertEquals(1, armor.getItemStack(ArmorType.HELMET.ordinal()).getCount());
        assertSame(ItemTypes.CARVED_PUMPKIN, inventory.getItemInHand().getItemType());
        assertSame(ItemTypes.CARVED_PUMPKIN, armor.getItemStack(ArmorType.HELMET.ordinal()).getItemType());
    }

    /**
     * Refuses to replace an occupied armor slot with part of a larger held stack. The existing helmet and full held
     * stack must remain unchanged because one hand slot cannot preserve both the helmet and remainder.
     */
    @Test
    void occupiedArmorSlotDoesNotConsumeLargerHeldStack() {
        var dimension = mock(Dimension.class);
        EntityPlayer player = (EntityPlayer) EntityTypes.PLAYER.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        ItemStack held = ItemTypes.CARVED_PUMPKIN.createItemStack(64);
        ItemStack helmet = ItemTypes.CARVED_PUMPKIN.createItemStack(1);
        var inventory = player.getContainer(ContainerTypes.INVENTORY);
        var armor = player.getContainer(ContainerTypes.ARMOR);
        inventory.setItemInHand(held);
        armor.setItemStack(ArmorType.HELMET.ordinal(), helmet);

        held.rightClickItemInAir(player);

        assertSame(held, inventory.getItemInHand());
        assertSame(helmet, armor.getItemStack(ArmorType.HELMET.ordinal()));
        assertEquals(64, inventory.getItemInHand().getCount());
    }
}
