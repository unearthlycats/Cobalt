package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.data.ItemTags;
import org.allaymc.api.item.type.ItemType;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.pdc.PersistentDataContainer;
import org.allaymc.api.pdc.PersistentDataType;
import org.allaymc.api.player.Player;
import org.allaymc.api.utils.identifier.Identifier;
import org.allaymc.api.world.Dimension;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code WolfTemptationSensorTest} verifies untamed bone and tamed meat
 * attraction, including the memory changes consumed by following behavior.
 */
@ExtendWith(AllayTestExtension.class)
class WolfTemptationSensorTest {

    /**
     * Selects a nearby bone-holder for an untamed Wolf and publishes the
     * attraction transition exactly once while the observation stays stable.
     */
    @Test
    void untamedWolfSelectsBoneHolderOnce() {
        var fixture = new Fixture(false, ItemTypes.BONE);
        fixture.sensor.sense(fixture.wolf);
        fixture.sensor.sense(fixture.wolf);

        verify(fixture.memory).put(MemoryTypes.NEAREST_FEEDING_PLAYER, 42L);
        verify(fixture.group, times(1)).addSyncedAction(any(Runnable.class));
    }

    /**
     * Selects a nearby player whose held item has the meat tag required to
     * attract a tamed Wolf.
     */
    @Test
    void tamedWolfSelectsMeatHolder() {
        var meat = mock(ItemType.class);
        when(meat.hasItemTag(ItemTags.IS_MEAT)).thenReturn(true);
        var fixture = new Fixture(true, meat);
        fixture.sensor.sense(fixture.wolf);

        verify(fixture.memory).put(MemoryTypes.NEAREST_FEEDING_PLAYER, 42L);
    }

    /**
     * {@code Fixture} wires one controlled player and a Wolf memory store for
     * deterministic temptation observations.
     */
    private static final class Fixture {
        /**
         * Wolf receiving the observation.
         */
        private final EntityIntelligent wolf = mock(EntityIntelligent.class);
        /**
         * Memory receiving the selected player runtime ID.
         */
        private final MemoryStorage memory = mock(MemoryStorage.class);
        /**
         * Group receiving synchronized metadata transitions.
         */
        private final BehaviorGroup group = mock(BehaviorGroup.class);
        /**
         * Sensor under observation.
         */
        private final WolfTemptationSensor sensor = new WolfTemptationSensor();

        /**
         * Creates an untamed or tamed Wolf whose sole nearby player holds the supplied item type.
         */
        private Fixture(boolean tamed, ItemType<?> itemType) {
            var dimension = mock(Dimension.class);
            var data = mock(PersistentDataContainer.class);
            var controller = mock(Player.class);
            var player = mock(EntityPlayer.class);
            var item = mock(ItemStack.class);
            doReturn(EntityTypes.WOLF).when(wolf).getEntityType();
            when(wolf.getDimension()).thenReturn(dimension);
            when(wolf.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
            when(wolf.getMemoryStorage()).thenReturn(memory);
            when(wolf.getBehaviorGroup()).thenReturn(group);
            when(wolf.getPersistentDataContainer()).thenReturn(data);
            when(data.get(any(Identifier.class), eq(PersistentDataType.STRING)))
                    .thenReturn(tamed ? UUID.randomUUID().toString() : null);
            when(data.getOrDefault(any(Identifier.class), eq(PersistentDataType.BOOLEAN), eq(false)))
                    .thenReturn(false);
            when(dimension.getPlayers()).thenReturn(Set.of(controller));
            when(controller.getControlledEntity()).thenReturn(player);
            when(player.isDead()).thenReturn(false);
            when(player.isPhantom()).thenReturn(false);
            when(player.getLocation()).thenReturn(new Location3d(4, 0, 0, dimension));
            when(player.getEyeHeight()).thenReturn(1.0);
            when(player.getRuntimeId()).thenReturn(42L);
            when(player.getItemInHand()).thenReturn(item);
            when(item.getCount()).thenReturn(1);
            doReturn(itemType).when(item).getItemType();
            when(memory.get(MemoryTypes.NEAREST_FEEDING_PLAYER)).thenReturn(null, 42L);
        }
    }
}
