package org.allaymc.server.entity.component.animal;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.pdc.PersistentDataContainer;
import org.allaymc.api.pdc.PersistentDataType;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.utils.DyeColor;
import org.allaymc.api.utils.identifier.Identifier;
import org.allaymc.api.world.Dimension;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.UUID;
import java.util.random.RandomGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code TameableAnimalInteractionTest} verifies taming-item consumption, persistent owner assignment, and the
 * client-visible success action for the common Wolf interaction path.
 */
@ExtendWith(AllayTestExtension.class)
class TameableAnimalInteractionTest {

    /**
     * Feeds a fish to an Ocelot, consuming it and publishing an accepted
     * interaction without assigning a Cat or Wolf owner UUID.
     */
    @Test
    void ocelotFishFeedingRemainsUntamed() {
        var dimension = mock(Dimension.class);
        var entity = mock(Entity.class);
        var player = mock(EntityPlayer.class);
        var item = mock(ItemStack.class);
        var random = mock(RandomGenerator.class);
        doReturn(org.allaymc.api.entity.type.EntityTypes.OCELOT).when(entity).getEntityType();
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        doReturn(ItemTypes.COD).when(item).getItemType();
        when(item.getCount()).thenReturn(1);
        when(random.nextInt(3)).thenReturn(0);

        assertTrue(TameableAnimalInteraction.handle(entity, player, item, random));

        verify(item).reduceCount(1);
        verify(entity).applyAction(SimpleEntityAction.IN_LOVE);
        verify(entity, org.mockito.Mockito.never()).broadcastState();
    }

    /**
     * Stores a successful Wolf owner and consumes one bone through the entity interaction handler.
     */
    @Test
    void successfulWolfTamingPersistsOwnerAndConsumesBone() {
        var dimension = mock(Dimension.class);
        var entity = mock(Entity.class);
        var player = mock(EntityPlayer.class);
        var item = mock(ItemStack.class);
        var persistentData = mock(PersistentDataContainer.class);
        var random = mock(RandomGenerator.class);
        var ownerUuid = UUID.randomUUID();

        doReturn(org.allaymc.api.entity.type.EntityTypes.WOLF).when(entity).getEntityType();
        when(entity.getPersistentDataContainer()).thenReturn(persistentData);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(persistentData.get(any(Identifier.class), eq(PersistentDataType.STRING))).thenReturn(null);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.getUniqueId()).thenReturn(ownerUuid);
        doReturn(ItemTypes.BONE).when(item).getItemType();
        when(item.getCount()).thenReturn(1);
        when(random.nextInt(3)).thenReturn(0);

        assertTrue(TameableAnimalInteraction.handle(entity, player, item, random));

        verify(item).reduceCount(1);
        verify(persistentData).set(any(Identifier.class), eq(PersistentDataType.STRING), eq(ownerUuid.toString()));
        verify(entity).applyAction(SimpleEntityAction.TAME_SUCCEEDED);
        verify(entity).broadcastState();
    }

    /**
     * Verifies a failed tame roll still consumes its accepted attempt and emits failure feedback without assigning an
     * owner.
     */
    @Test
    void failedWolfTamingConsumesAttemptWithoutOwnerAssignment() {
        var dimension = mock(Dimension.class);
        var entity = mock(Entity.class);
        var player = mock(EntityPlayer.class);
        var item = mock(ItemStack.class);
        var persistentData = mock(PersistentDataContainer.class);
        var random = mock(RandomGenerator.class);

        doReturn(org.allaymc.api.entity.type.EntityTypes.WOLF).when(entity).getEntityType();
        when(entity.getPersistentDataContainer()).thenReturn(persistentData);
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(persistentData.get(any(Identifier.class), eq(PersistentDataType.STRING))).thenReturn(null);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        doReturn(ItemTypes.BONE).when(item).getItemType();
        when(item.getCount()).thenReturn(1);
        when(random.nextInt(3)).thenReturn(1);

        assertTrue(TameableAnimalInteraction.handle(entity, player, item, random));

        verify(item).reduceCount(1);
        verify(entity).applyAction(SimpleEntityAction.TAME_FAILED);
        verify(persistentData, org.mockito.Mockito.never())
                .set(any(Identifier.class), eq(PersistentDataType.STRING), any(String.class));
    }

    /**
     * Changes a tamed Wolf's collar to the held dye and consumes exactly one item.
     * The owner does not need to be the player applying the dye.
     */
    @Test
    void tamedPetCanBeDyedByAnotherPlayer() {
        var entity = mock(Entity.class);
        var player = mock(EntityPlayer.class);
        var persistentData = mock(PersistentDataContainer.class);
        var ownerUuid = UUID.randomUUID();
        var dye = ItemTypes.BLUE_DYE.createItemStack(2);

        doReturn(org.allaymc.api.entity.type.EntityTypes.WOLF).when(entity).getEntityType();
        when(entity.getPersistentDataContainer()).thenReturn(persistentData);
        when(persistentData.get(any(Identifier.class), eq(PersistentDataType.STRING))).thenReturn(ownerUuid.toString());
        when(persistentData.getOrDefault(
                any(Identifier.class),
                eq(PersistentDataType.INTEGER),
                eq(DyeColor.RED.ordinal())
        )).thenReturn(DyeColor.RED.ordinal());
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());

        assertTrue(TameableAnimalInteraction.handle(entity, player, dye));

        assertEquals(1, dye.getCount());
        verify(persistentData).set(any(Identifier.class), eq(PersistentDataType.INTEGER), eq(DyeColor.BLUE.ordinal()));
        verify(entity).broadcastState();
    }
}
