package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.container.interfaces.ArmorContainer;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.interfaces.EntityProjectile;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.player.Player;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code EndermanGazeSensorTest} verifies Enderman gaze acquisition, anger duration, and recent damage retaliation.
 * The tests protect the Bedrock dwell and pumpkin rules, keep Creative players passive, resolve projectile hits to
 * shooters, and ensure proximity alone never becomes a combat target.
 */
class EndermanGazeSensorTest {

    /**
     * Acquires a survival player after five continuous gaze ticks, including beyond the previous 16-block limit.
     * The target memory must contain the player's runtime ID rather than a proximity-only observation.
     */
    @Test
    void gazeAtHeadAcquiresSurvivalPlayer() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var enderman = mock(EntityIntelligent.class);
        when(enderman.getDimension()).thenReturn(dimension);
        when(enderman.getMemoryStorage()).thenReturn(memory);
        when(enderman.getLocation()).thenReturn(new Location3d(0, 0, 32, dimension));
        when(enderman.getEyeHeight()).thenReturn(3.0);
        when(enderman.getTick()).thenReturn(0L, 5L);

        var player = mock(EntityPlayer.class);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isDead()).thenReturn(false);
        when(player.getDimension()).thenReturn(dimension);
        when(player.getEyeHeight()).thenReturn(1.62);
        when(player.getRuntimeId()).thenReturn(41L);
        when(player.getLocation()).thenReturn(new Location3d(
                0, 0, 0, -Math.toDegrees(Math.atan2(1.08, 32)), 0, dimension
        ));
        var controller = mock(Player.class);
        when(controller.getControlledEntity()).thenReturn(player);
        when(dimension.getPlayers()).thenReturn(Set.of(controller));

        var sensor = new EndermanGazeSensor();
        sensor.sense(enderman);
        verify(memory, never()).put(MemoryTypes.ATTACK_TARGET, 41L);
        sensor.sense(enderman);

        verify(memory).put(MemoryTypes.ATTACK_TARGET, 41L);
    }

    /**
     * Leaves Creative players out of new gaze targets even when their view ray is aligned.
     * The sensor must not convert passive awareness into hostility for a protected game mode.
     */
    @Test
    void creativePlayerCannotProvokeThroughGaze() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var enderman = mock(EntityIntelligent.class);
        when(enderman.getDimension()).thenReturn(dimension);
        when(enderman.getMemoryStorage()).thenReturn(memory);
        when(enderman.getLocation()).thenReturn(new Location3d(0, 0, 4, dimension));
        when(enderman.getEyeHeight()).thenReturn(3.0);

        var player = mock(EntityPlayer.class);
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        when(player.isDead()).thenReturn(false);
        when(player.getEyeHeight()).thenReturn(1.62);
        when(player.getLocation()).thenReturn(new Location3d(0, 0, 0, -15.1, 0, dimension));
        var controller = mock(Player.class);
        when(controller.getControlledEntity()).thenReturn(player);
        when(dimension.getPlayers()).thenReturn(Set.of(controller));

        new EndermanGazeSensor().sense(enderman);

        verify(memory, never()).put(MemoryTypes.ATTACK_TARGET, 0L);
    }

    /**
     * Rejects a gaze candidate wearing a carved pumpkin even after the required dwell interval.
     * This preserves Bedrock's explicit Enderman gaze exception rather than treating the helmet as cosmetic.
     */
    @Test
    void carvedPumpkinPreventsGazeAcquisition() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var enderman = mock(EntityIntelligent.class);
        when(enderman.getDimension()).thenReturn(dimension);
        when(enderman.getMemoryStorage()).thenReturn(memory);
        when(enderman.getLocation()).thenReturn(new Location3d(0, 0, 4, dimension));
        when(enderman.getEyeHeight()).thenReturn(3.0);
        when(enderman.getTick()).thenReturn(0L, 5L);

        var player = mock(EntityPlayer.class);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.isDead()).thenReturn(false);
        when(player.getDimension()).thenReturn(dimension);
        when(player.getEyeHeight()).thenReturn(1.62);
        when(player.getRuntimeId()).thenReturn(41L);
        when(player.getLocation()).thenReturn(new Location3d(0, 0, 0, -15.1, 0, dimension));
        when(player.hasContainer(ContainerTypes.ARMOR)).thenReturn(true);
        var armor = mock(ArmorContainer.class);
        var pumpkin = mock(ItemStack.class);
        when(player.getContainer(ContainerTypes.ARMOR)).thenReturn(armor);
        when(armor.getHelmet()).thenReturn(pumpkin);
        doReturn(ItemTypes.CARVED_PUMPKIN).when(pumpkin).getItemType();
        var controller = mock(Player.class);
        when(controller.getControlledEntity()).thenReturn(player);
        when(dimension.getPlayers()).thenReturn(Set.of(controller));

        var sensor = new EndermanGazeSensor();
        sensor.sense(enderman);
        sensor.sense(enderman);

        verify(memory, never()).put(MemoryTypes.ATTACK_TARGET, 41L);
    }

    /**
     * Retains a valid target until the 25-second anger window ends, then clears its target memory.
     * This verifies the configured duration at its exact expiry boundary rather than only testing acquisition.
     */
    @Test
    void validTargetExpiresAtBedrockAngerDuration() {
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var memory = mock(MemoryStorage.class);
        var enderman = mock(EntityIntelligent.class);
        var target = mock(EntityPlayer.class);
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(dimension.getPlayers()).thenReturn(Set.of());
        when(entityManager.getEntity(41L)).thenReturn(target);
        when(enderman.getDimension()).thenReturn(dimension);
        when(enderman.getMemoryStorage()).thenReturn(memory);
        when(enderman.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(enderman.getTick()).thenReturn(10L, 509L, 510L);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(41L, 41L, 41L);
        when(target.isDead()).thenReturn(false);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(2, 0, 0, dimension));
        when(target.getGameMode()).thenReturn(GameMode.SURVIVAL);

        var sensor = new EndermanGazeSensor();
        sensor.sense(enderman);
        sensor.sense(enderman);
        sensor.sense(enderman);

        verify(memory, times(1)).clear(MemoryTypes.ATTACK_TARGET);
    }

    /**
     * Resolves a recent projectile hit to its living shooter before setting retaliation memory.
     * This prevents Endermen from treating an arrow entity itself as the combat target.
     */
    @Test
    void projectileDamageTargetsShooter() {
        var dimension = mock(Dimension.class);
        var memory = mock(MemoryStorage.class);
        var enderman = mock(EntityIntelligent.class);
        var damage = mock(DamageContainer.class);
        var arrow = mock(EntityProjectile.class);
        var shooter = mock(EntityPlayer.class);
        when(enderman.getDimension()).thenReturn(dimension);
        when(enderman.getMemoryStorage()).thenReturn(memory);
        when(enderman.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(enderman.getTick()).thenReturn(100L);
        when(enderman.getLastDamage()).thenReturn(damage);
        when(enderman.getLastDamageTime()).thenReturn(95L);
        when(damage.getAttacker()).thenReturn(arrow);
        when(arrow.getShooter()).thenReturn(shooter);
        when(shooter.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(shooter.isDead()).thenReturn(false);
        when(shooter.getDimension()).thenReturn(dimension);
        when(shooter.getRuntimeId()).thenReturn(73L);
        when(shooter.getLocation()).thenReturn(new Location3d(2, 0, 0, dimension));

        new EndermanGazeSensor().sense(enderman);

        verify(memory).put(MemoryTypes.ATTACK_TARGET, 73L);
    }
}
