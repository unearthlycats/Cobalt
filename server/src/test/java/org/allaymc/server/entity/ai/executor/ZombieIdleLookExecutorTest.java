package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.server.entity.ai.controller.LookController;
import org.allaymc.server.entity.ai.memory.MemoryStorageImpl;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * {@code ZombieIdleLookExecutorTest} verifies stateful ambient glances, live player tracking, and smooth return-to-body rotation.
 * The tests ensure look behavior uses cached observations and remains independent from the Zombie's movement destination.
 */
class ZombieIdleLookExecutorTest {

    /**
     * Waits through the randomized initial delay, then confirms one idle direction remains fixed for its action duration.
     * Expiry must clear only the owned look target so {@code LookController} can gradually return the head toward body yaw.
     */
    @Test
    void idleLookIsScheduledAndHeldBeforeReturningToBody() {
        var dimension = mock(Dimension.class);
        var memory = new MemoryStorageImpl();
        var zombie = createZombie(dimension, memory);
        var headYaw = (EntityHeadYawComponent) zombie;
        headYaw.setHeadYaw(60.0);
        var executor = new ZombieIdleLookExecutor();
        executor.onStart(zombie);

        for (int tick = 0; tick <= 90 && memory.get(MemoryTypes.LOOK_TARGET) == null; tick++) {
            executor.execute(zombie);
        }

        var firstTarget = memory.get(MemoryTypes.LOOK_TARGET);
        assertNotNull(firstTarget);
        double targetX = firstTarget.x();
        double targetY = firstTarget.y();
        double targetZ = firstTarget.z();
        for (int tick = 0; tick < 5; tick++) {
            executor.execute(zombie);
            assertSame(firstTarget, memory.get(MemoryTypes.LOOK_TARGET));
            assertEquals(targetX, firstTarget.x());
            assertEquals(targetY, firstTarget.y());
            assertEquals(targetZ, firstTarget.z());
        }

        for (int tick = 0; tick < 31 && memory.get(MemoryTypes.LOOK_TARGET) != null; tick++) {
            executor.execute(zombie);
        }
        assertNull(memory.get(MemoryTypes.LOOK_TARGET));

        new LookController(true, true, 24).control(zombie);
        assertEquals(48.0, headYaw.getHeadYaw());

        for (int tick = 0; tick <= 140 && memory.get(MemoryTypes.LOOK_TARGET) == null; tick++) {
            executor.execute(zombie);
        }
        var nextTarget = memory.get(MemoryTypes.LOOK_TARGET);
        assertNotNull(nextTarget);
        assertTrue(targetX != nextTarget.x() || targetY != nextTarget.y() || targetZ != nextTarget.z());
    }

    /**
     * Holds a small ambient head glance while a route remains active.
     * The glance target stays fixed during its duration and does not replace the roaming destination.
     */
    @Test
    void walkingGlanceStaysStableWithoutChangingNavigation() {
        var dimension = mock(Dimension.class);
        var memory = new MemoryStorageImpl();
        var routeTarget = new Vector3d(8, 64, 0);
        memory.put(MemoryTypes.MOVE_TARGET, routeTarget);
        memory.put(MemoryTypes.LOOK_TARGET, routeTarget);
        var zombie = createZombie(dimension, memory);
        var executor = new ZombieIdleLookExecutor();
        executor.onStart(zombie);

        for (int tick = 0; tick <= 90 && memory.get(MemoryTypes.LOOK_TARGET) == routeTarget; tick++) {
            executor.execute(zombie);
        }

        var glanceTarget = memory.get(MemoryTypes.LOOK_TARGET);
        assertNotNull(glanceTarget);
        assertTrue(glanceTarget != routeTarget);
        double targetX = glanceTarget.x();
        double targetY = glanceTarget.y();
        double targetZ = glanceTarget.z();
        for (int tick = 0; tick < 5; tick++) {
            executor.execute(zombie);
            assertSame(glanceTarget, memory.get(MemoryTypes.LOOK_TARGET));
            assertEquals(targetX, glanceTarget.x());
            assertEquals(targetY, glanceTarget.y());
            assertEquals(targetZ, glanceTarget.z());
            assertSame(routeTarget, memory.get(MemoryTypes.MOVE_TARGET));
        }
    }

    /**
     * Tracks a stationary Zombie's cached player on successive AI ticks while the player's position changes.
     * The same look vector is updated in place, and target loss clears it for the controller's gradual return behavior.
     */
    @Test
    void detectedPlayerIsTrackedInPlaceAndLookReturnsAfterLoss() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(dimension.getEntityManager()).thenReturn(manager);
        var memory = new MemoryStorageImpl();
        memory.put(MemoryTypes.NEAREST_PLAYER, 42L);
        var zombie = createZombie(dimension, memory);
        var player = mock(EntityPlayer.class);
        when(manager.getEntity(42L)).thenReturn(player);
        when(player.isAlive()).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(player.getEyeHeight()).thenReturn(1.6);
        var firstPlayerLocation = new Location3d(10, 64, 0, dimension);
        var movedPlayerLocation = new Location3d(0, 64, -10, dimension);
        when(player.getLocation()).thenReturn(
                firstPlayerLocation, firstPlayerLocation, movedPlayerLocation, movedPlayerLocation
        );
        var executor = new ZombieIdleLookExecutor();
        executor.onStart(zombie);

        assertTrue(executor.execute(zombie));
        Vector3dc target = memory.get(MemoryTypes.LOOK_TARGET);
        assertNotNull(target);
        assertEquals(10, target.x());
        assertEquals(65.6, target.y(), 1.0E-9);
        new LookController(true, true, 24).control(zombie);
        var headYaw = (EntityHeadYawComponent) zombie;
        assertEquals(-12.0, headYaw.getHeadYaw());

        assertTrue(executor.execute(zombie));
        assertSame(target, memory.get(MemoryTypes.LOOK_TARGET));
        assertEquals(0, target.x());
        assertEquals(-10, target.z());
        new LookController(true, true, 24).control(zombie);
        assertEquals(-24.0, headYaw.getHeadYaw());

        memory.put(MemoryTypes.NEAREST_PLAYER, null);
        assertTrue(executor.execute(zombie));
        assertNull(memory.get(MemoryTypes.LOOK_TARGET));
        new LookController(true, true, 24).control(zombie);
        assertEquals(-12.0, headYaw.getHeadYaw());
        assertNull(zombie.getMoveTarget());
    }

    /**
     * Observes a nearby Creative player from rest without creating attack or movement intent.
     * Player movement updates the same look vector, and losing the cached observation releases it for smooth idle return.
     */
    @Test
    void creativePlayerIsObservedPassivelyWhileZombieIsStationary() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(dimension.getEntityManager()).thenReturn(manager);
        var memory = new MemoryStorageImpl();
        memory.put(MemoryTypes.NEAREST_PLAYER, 42L);
        var zombie = createZombie(dimension, memory);
        var player = mock(EntityPlayer.class);
        var playerLocation = new AtomicReference<>(new Location3d(10, 64, 0, dimension));
        when(manager.getEntity(42L)).thenReturn(player);
        when(player.isAlive()).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        when(player.getEyeHeight()).thenReturn(1.6);
        when(player.getLocation()).thenAnswer(invocation -> playerLocation.get());
        var executor = new ZombieIdleLookExecutor();
        executor.onStart(zombie);

        for (int tick = 0; tick < 60; tick++) {
            executor.execute(zombie);
            var target = memory.get(MemoryTypes.LOOK_TARGET);
            if (target != null && target.x() == 10 && Math.abs(target.y() - 65.6) < 1.0E-9) {
                break;
            }
        }

        Vector3dc observedTarget = memory.get(MemoryTypes.LOOK_TARGET);
        assertNotNull(observedTarget);
        assertEquals(10, observedTarget.x());
        assertEquals(65.6, observedTarget.y(), 1.0E-9);
        assertNull(memory.get(MemoryTypes.ATTACK_TARGET));
        assertNull(memory.get(MemoryTypes.MOVE_TARGET));

        playerLocation.set(new Location3d(0, 64, 10, dimension));
        executor.execute(zombie);
        assertSame(observedTarget, memory.get(MemoryTypes.LOOK_TARGET));
        assertEquals(0, observedTarget.x());
        assertEquals(10, observedTarget.z());

        memory.put(MemoryTypes.NEAREST_PLAYER, null);
        executor.execute(zombie);
        assertNull(memory.get(MemoryTypes.LOOK_TARGET));
        assertNull(memory.get(MemoryTypes.MOVE_TARGET));
    }

    /**
     * Allows a roaming Zombie to glance at a Creative player without replacing its current navigation destination.
     * The observed player's movement updates look memory only and never creates an attack target.
     */
    @Test
    void creativePlayerGlanceWhileWalkingPreservesRoamingRoute() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(dimension.getEntityManager()).thenReturn(manager);
        var memory = new MemoryStorageImpl();
        memory.put(MemoryTypes.NEAREST_PLAYER, 42L);
        var zombie = createZombie(dimension, memory);
        var routeTarget = new Vector3d(8, 64, 0);
        memory.put(MemoryTypes.MOVE_TARGET, routeTarget);
        memory.put(MemoryTypes.LOOK_TARGET, routeTarget);
        var player = mock(EntityPlayer.class);
        var playerLocation = new AtomicReference<>(new Location3d(0, 64, 8, dimension));
        when(manager.getEntity(42L)).thenReturn(player);
        when(player.isAlive()).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.CREATIVE);
        when(player.getEyeHeight()).thenReturn(1.6);
        when(player.getLocation()).thenAnswer(invocation -> playerLocation.get());
        var executor = new ZombieIdleLookExecutor();
        executor.onStart(zombie);

        Vector3dc observedTarget = null;
        for (int tick = 0; tick < 500; tick++) {
            executor.execute(zombie);
            var target = memory.get(MemoryTypes.LOOK_TARGET);
            if (target != null && target.x() == 0 && Math.abs(target.y() - 65.6) < 1.0E-9) {
                observedTarget = target;
                break;
            }
        }

        assertNotNull(observedTarget);
        assertSame(routeTarget, memory.get(MemoryTypes.MOVE_TARGET));
        assertNull(memory.get(MemoryTypes.ATTACK_TARGET));
        playerLocation.set(new Location3d(0, 64, -8, dimension));
        executor.execute(zombie);
        assertSame(observedTarget, memory.get(MemoryTypes.LOOK_TARGET));
        assertEquals(-8, observedTarget.z());
        assertSame(routeTarget, memory.get(MemoryTypes.MOVE_TARGET));
    }

    /**
     * Preserves an active shelter look while the Zombie is burning.
     * Core idle behavior must yield to the shelter executor rather than overwrite its protected destination.
     */
    @Test
    void burningZombieLeavesShelterLookTargetUntouched() {
        var dimension = mock(Dimension.class);
        var memory = new MemoryStorageImpl();
        var shelterTarget = new Vector3d(4, 65, 4);
        memory.put(MemoryTypes.LOOK_TARGET, shelterTarget);
        memory.put(MemoryTypes.MOVE_TARGET, shelterTarget);
        var zombie = createZombie(dimension, memory);
        when(zombie.isOnFire()).thenReturn(true);
        var executor = new ZombieIdleLookExecutor();
        executor.onStart(zombie);

        assertTrue(executor.execute(zombie));
        assertSame(shelterTarget, memory.get(MemoryTypes.LOOK_TARGET));
        assertSame(shelterTarget, memory.get(MemoryTypes.MOVE_TARGET));
    }

    /**
     * Creates a stationary test Zombie with shared in-memory look and movement targets.
     * The helper connects mocked interface defaults to a real AI memory store so executor and controller changes are observable.
     */
    private EntityIntelligent createZombie(Dimension dimension, MemoryStorageImpl memory) {
        var zombie = mock(EntityIntelligent.class, withSettings().extraInterfaces(EntityHeadYawComponent.class));
        when(zombie.getMemoryStorage()).thenReturn(memory);
        when(zombie.getDimension()).thenReturn(dimension);
        when(zombie.getLocation()).thenReturn(new Location3d(0, 64, 0, 0, 0, dimension));
        when(zombie.getEyeHeight()).thenReturn(1.0);
        when(zombie.getRuntimeId()).thenReturn(123L);
        when(zombie.isOnFire()).thenReturn(false);
        when(zombie.hasMoveDirection()).thenReturn(false);
        when(zombie.isPitchEnabled()).thenReturn(false);
        when(zombie.getLookTarget()).thenAnswer(invocation -> memory.get(MemoryTypes.LOOK_TARGET));
        when(zombie.getMoveTarget()).thenAnswer(invocation -> memory.get(MemoryTypes.MOVE_TARGET));
        doAnswer(invocation -> {
            memory.put(MemoryTypes.LOOK_TARGET, invocation.getArgument(0));
            return null;
        }).when(zombie).setLookTarget(any());
        when(zombie.trySetLocation(any())).thenReturn(true);
        var headYaw = (EntityHeadYawComponent) zombie;
        var currentHeadYaw = new AtomicReference<>(0.0);
        when(headYaw.getHeadYaw()).thenAnswer(invocation -> currentHeadYaw.get());
        doAnswer(invocation -> {
            currentHeadYaw.set(invocation.getArgument(0));
            return null;
        }).when(headYaw).setHeadYaw(anyDouble());
        return zombie;
    }
}
