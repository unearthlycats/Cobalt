package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.pdc.PersistentDataContainer;
import org.allaymc.api.pdc.PersistentDataType;
import org.allaymc.api.player.Player;
import org.allaymc.api.utils.identifier.Identifier;
import org.allaymc.api.world.Dimension;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code CatTemptationSensorTest} verifies fish attraction memory and metadata transition scheduling.
 */
@ExtendWith(AllayTestExtension.class)
class CatTemptationSensorTest {

    /**
     * Selects a nearby fish-holder, avoids repeated broadcasts, and clears attraction after the fish disappears.
     * The queued state changes must align with the same memory that drives the Cat's approach behavior.
     */
    @Test
    void fishHoldingPlayerStartsAndEndsTemptation() {
        var dimension = mock(Dimension.class);
        var cat = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var group = mock(BehaviorGroup.class);
        var data = mock(PersistentDataContainer.class);
        var controller = mock(Player.class);
        var player = mock(EntityPlayer.class);
        var cod = mock(ItemStack.class);
        doReturn(EntityTypes.CAT).when(cat).getEntityType();
        when(cat.getDimension()).thenReturn(dimension);
        when(cat.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(cat.getEyeHeight()).thenReturn(1.0);
        when(cat.getMemoryStorage()).thenReturn(memory);
        when(cat.getBehaviorGroup()).thenReturn(group);
        when(cat.getPersistentDataContainer()).thenReturn(data);
        when(data.get(any(Identifier.class), eq(PersistentDataType.STRING))).thenReturn(null);
        when(dimension.getPlayers()).thenReturn(Set.of(controller));
        when(controller.getControlledEntity()).thenReturn(player);
        when(player.isDead()).thenReturn(false);
        when(player.isPhantom()).thenReturn(false);
        when(player.isSprinting()).thenReturn(false);
        when(player.getMotion()).thenReturn(new Vector3d());
        when(player.getLocation()).thenReturn(new Location3d(4, 0, 0, dimension));
        when(player.getEyeHeight()).thenReturn(1.0);
        when(player.getRuntimeId()).thenReturn(42L);
        when(player.getItemInHand()).thenReturn(cod, cod, null);
        when(cod.getCount()).thenReturn(1);
        doReturn(ItemTypes.COD).when(cod).getItemType();
        when(memory.get(MemoryTypes.NEAREST_FEEDING_PLAYER)).thenReturn(null, 42L, 42L);
        var sensor = new CatTemptationSensor();
        sensor.sense(cat);
        sensor.sense(cat);
        sensor.sense(cat);

        verify(memory).put(MemoryTypes.NEAREST_FEEDING_PLAYER, 42L);
        verify(memory).put(MemoryTypes.NEAREST_FEEDING_PLAYER, null);
        verify(group, times(2)).addSyncedAction(any(Runnable.class));
    }

    /**
     * Makes a moving fish-holder frighten the Cat even without sneaking and retains the flee target during recovery.
     * The sensor must not replace the fear state with attraction on its next observation.
     */
    @Test
    void nearbyMovingFishHolderTriggersFearAndRecovery() {
        var dimension = mock(Dimension.class);
        var cat = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var group = mock(BehaviorGroup.class);
        var data = mock(PersistentDataContainer.class);
        var controller = mock(Player.class);
        var player = mock(EntityPlayer.class);
        var cod = mock(ItemStack.class);
        doReturn(EntityTypes.CAT).when(cat).getEntityType();
        when(cat.getDimension()).thenReturn(dimension);
        when(cat.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(cat.getEyeHeight()).thenReturn(1.0);
        when(cat.getTick()).thenReturn(10L, 20L);
        when(cat.getMemoryStorage()).thenReturn(memory);
        when(cat.getBehaviorGroup()).thenReturn(group);
        when(cat.getPersistentDataContainer()).thenReturn(data);
        when(data.get(any(Identifier.class), eq(PersistentDataType.STRING))).thenReturn(null);
        when(dimension.getPlayers()).thenReturn(Set.of(controller));
        when(controller.getControlledEntity()).thenReturn(player);
        when(player.isDead()).thenReturn(false);
        when(player.isPhantom()).thenReturn(false);
        when(player.isSprinting()).thenReturn(true, false);
        when(player.getMotion()).thenReturn(new Vector3d());
        when(player.getLocation()).thenReturn(new Location3d(4, 0, 0, dimension));
        when(player.getEyeHeight()).thenReturn(1.0);
        when(player.getRuntimeId()).thenReturn(42L);
        when(player.getItemInHand()).thenReturn(cod);
        when(cod.getCount()).thenReturn(1);
        doReturn(ItemTypes.COD).when(cod).getItemType();
        when(memory.get(MemoryTypes.NEAREST_FEEDING_PLAYER)).thenReturn(null);
        when(memory.get(MemoryTypes.FEAR_TARGET)).thenReturn(null, 42L);

        var sensor = new CatTemptationSensor();
        sensor.sense(cat);
        sensor.sense(cat);

        verify(memory).put(MemoryTypes.FEAR_TARGET, 42L);
        verify(memory, org.mockito.Mockito.never()).put(MemoryTypes.NEAREST_FEEDING_PLAYER, 42L);
    }
}
