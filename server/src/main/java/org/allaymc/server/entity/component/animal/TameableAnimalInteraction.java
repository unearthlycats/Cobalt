package org.allaymc.server.entity.component.animal;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.component.ItemDyeComponent;
import org.allaymc.api.item.interfaces.ItemAirStack;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.utils.DyeColor;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;

import java.util.Objects;
import java.util.random.RandomGenerator;
import java.util.concurrent.ThreadLocalRandom;

/**
 * {@code TameableAnimalInteraction} handles Wolf and Cat taming, owner sit commands, and dyeable pet collars.
 * The helper is called only from the common entity interaction path and declines every other entity type or item.
 *
 * <p>
 * Taming consumes the offered item outside Creative mode, rolls once per accepted attempt, and persists the successful
 * player's UUID before broadcasting ownership state. Any non-spectator may dye a tamed pet's collar, while only its
 * owner may toggle sitting with an empty hand; state updates are broadcast for Bedrock metadata.
 */
public final class TameableAnimalInteraction {

    /**
     * Prevents construction of the stateless interaction dispatcher.
     */
    private TameableAnimalInteraction() {
    }

    /**
     * Handles supported taming, collar dyeing, or owner sit interactions and reports whether the input was accepted.
     * Dyeing requires a nonempty dye stack and a changed color; sit commands require the owner and an empty hand.
     */
    public static boolean handle(Entity entity, EntityPlayer player, ItemStack itemStack) {
        return handle(entity, player, itemStack, ThreadLocalRandom.current());
    }

    /**
     * Applies taming, collar dyeing, or a sit command using the supplied random source.
     * Tests can control tame outcomes; runtime callers use the public overload, and accepted non-Creative item actions
     * consume exactly one item while Creative players retain their stacks.
     */
    static boolean handle(Entity entity, EntityPlayer player, ItemStack itemStack, RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        if (entity.getEntityType() == EntityTypes.OCELOT
                && (itemStack != null && itemStack.getCount() > 0)
                && (itemStack.getItemType() == ItemTypes.COD || itemStack.getItemType() == ItemTypes.SALMON)
                && player.getGameMode() != GameMode.SPECTATOR) {
            if (player.getGameMode() != GameMode.CREATIVE) {
                consumeOne(player, itemStack);
            }
            if (random.nextInt(3) == 0) {
                entity.applyAction(SimpleEntityAction.IN_LOVE);
            }
            entity.getDimension().addSound(entity.getLocation(), new CustomSound(SoundNames.MOB_CAT_HISS));
            return true;
        }
        if (!TameableAnimalData.isTameable(entity) || player == null || player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }

        var ownerUuid = TameableAnimalData.getOwnerUuid(entity);
        if (ownerUuid != null) {
            if (itemStack instanceof ItemDyeComponent dyeComponent && itemStack.getCount() > 0) {
                DyeColor newColor = dyeComponent.getDyeColor();
                if (newColor == TameableAnimalData.getCollarColor(entity)) {
                    return false;
                }
                TameableAnimalData.setCollarColor(entity, newColor);
                if (player.getGameMode() != GameMode.CREATIVE) {
                    consumeOne(player, itemStack);
                }
                entity.broadcastState();
                return true;
            }
            if (!ownerUuid.equals(player.getUniqueId())
                    || itemStack == null
                    || itemStack.getItemType() != ItemTypes.AIR) {
                return false;
            }
            TameableAnimalData.setSitting(entity, !TameableAnimalData.isSitting(entity));
            entity.broadcastState();
            return true;
        }

        if (!isTamingItem(entity, itemStack)) {
            return false;
        }
        if (player.getGameMode() != GameMode.CREATIVE) {
            consumeOne(player, itemStack);
        }
        boolean tamed = random.nextInt(3) == 0;
        if (tamed) {
            TameableAnimalData.setOwner(entity, player.getUniqueId());
            entity.applyAction(SimpleEntityAction.TAME_SUCCEEDED);
            String sound = entity.getEntityType() == EntityTypes.WOLF
                    ? SoundNames.MOB_WOLF_BARK
                    : SoundNames.MOB_CAT_MEOW;
            entity.getDimension().addSound(entity.getLocation(), new CustomSound(sound));
            entity.broadcastState();
        } else {
            entity.applyAction(SimpleEntityAction.TAME_FAILED);
            entity.getDimension().addSound(entity.getLocation(), new CustomSound(
                    entity.getEntityType() == EntityTypes.WOLF
                            ? SoundNames.MOB_WOLF_WHINE
                            : SoundNames.MOB_CAT_HISS
            ));
        }
        return true;
    }

    /**
     * Returns whether the item matches the supported species-specific taming food.
     */
    private static boolean isTamingItem(Entity entity, ItemStack itemStack) {
        if (itemStack == null || itemStack.getCount() <= 0) {
            return false;
        }
        if (entity.getEntityType() == EntityTypes.WOLF) {
            return itemStack.getItemType() == ItemTypes.BONE;
        }
        return itemStack.getItemType() == ItemTypes.COD || itemStack.getItemType() == ItemTypes.SALMON;
    }

    /**
     * Decrements exactly one held item and clears the hand after the final item is consumed.
     */
    private static void consumeOne(EntityPlayer player, ItemStack itemStack) {
        itemStack.reduceCount(1);
        if (itemStack.getCount() == 0) {
            player.setItemInHand(ItemAirStack.AIR_STACK);
        }
    }
}
