package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.physics.EntityPhysicsEngine;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentCaptor.forClass;

/**
 * {@code PassiveAnimalIdleLookExecutorTest} verifies early ambient activation, independently randomized timing, and
 * selection of cached player, nearby living-entity, and random look targets. It protects the idle behavior from
 * reintroducing a long spawn pause or replacing movement intent.
 */
class PassiveAnimalIdleLookExecutorTest {

    /**
     * Keeps a sheep's initial idle-look timer below its first scheduled action, then confirms an action starts within
     * the profile's upper delay bound. An empty spatial query exercises the random-direction fallback.
     */
    @Test
    void firstAmbientLookStartsWithinInitialDelay() {
        var dimension = createDimension(List.of());
        var sheep = createAnimal(dimension);
        var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.SHEEP);
        var currentTick = new AtomicInteger();
        var firstLookTick = new AtomicInteger();
        doAnswer(invocation -> {
            firstLookTick.compareAndSet(0, currentTick.get());
            return null;
        }).when(sheep).setLookTarget(any());
        executor.onStart(sheep);

        for (int tick = 1; tick <= 19; tick++) {
            currentTick.set(tick);
            executor.execute(sheep);
        }
        verify(sheep).setLookTarget(any());
        assertTrue(firstLookTick.get() >= 5 && firstLookTick.get() <= 18);
    }

    /**
     * Starts several newly activated chickens and records their first look ticks to verify independent initial delays.
     * The observations must span multiple ticks rather than synchronizing every mob to one shared startup moment.
     */
    @Test
    void initialLookTimersAreIndividuallyDistributed() {
        var dimension = createDimension(List.of());
        var firstLookTicks = new ArrayList<Integer>();

        for (int animalIndex = 0; animalIndex < 24; animalIndex++) {
            var chicken = createAnimal(dimension);
            when(chicken.getRuntimeId()).thenReturn((long) animalIndex + 1);
            var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.CHICKEN);
            var currentTick = new AtomicInteger();
            var firstLookTick = new AtomicInteger();
            doAnswer(invocation -> {
                firstLookTick.compareAndSet(0, currentTick.get());
                return null;
            }).when(chicken).setLookTarget(any());
            executor.onStart(chicken);

            for (int tick = 1; tick <= 28; tick++) {
                currentTick.set(tick);
                executor.execute(chicken);
            }
            assertTrue(firstLookTick.get() >= 3 && firstLookTick.get() <= 12);
            firstLookTicks.add(firstLookTick.get());
        }

        assertTrue(firstLookTicks.stream().distinct().count() >= 4);
    }

    /**
     * Resolves the cached nearest-player runtime ID and returns its eye position only when the selection roll chooses
     * player attention. This prevents ambient looking from continuously tracking every sensed player.
     */
    @Test
    void playerLookUsesCachedNearestPlayerMemory() {
        var dimension = createDimension(List.of());
        var manager = dimension.getEntityManager();
        var sheep = createAnimal(dimension);
        var memory = sheep.getMemoryStorage();
        var player = mock(EntityPlayer.class);
        when(memory.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(42L);
        when(manager.getEntity(42L)).thenReturn(player);
        when(player.isDead()).thenReturn(false);
        when(player.getLocation()).thenReturn(new Location3d(2.5, 64, 0.5, dimension));
        when(player.getEyeHeight()).thenReturn(1.6);

        var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.SHEEP);
        var target = executor.chooseTarget(sheep, 0.1);

        assertEquals(2.5, target.x());
        assertEquals(65.6, target.y(), 1.0E-9);
        assertEquals(0.5, target.z());
    }

    /**
     * Moves a selected player during one stationary glance and verifies the same look vector follows the player's new
     * eye position. The vector identity must remain stable so the ambient executor retains ownership of shared memory.
     */
    @Test
    void activePlayerGlanceTracksCurrentPositionWithoutReplacingLookMemory() {
        var dimension = createDimension(List.of());
        var manager = dimension.getEntityManager();
        var sheep = createAnimal(dimension);
        var memory = sheep.getMemoryStorage();
        var player = mock(EntityPlayer.class);
        var playerLocation = new AtomicReference<>(new Location3d(7.5, 64, 0.5, dimension));
        var lookTarget = new AtomicReference<Vector3dc>();
        when(memory.get(MemoryTypes.NEAREST_PLAYER)).thenReturn(42L);
        when(memory.get(MemoryTypes.MOVE_TARGET)).thenReturn(null);
        when(memory.get(MemoryTypes.LOOK_TARGET)).thenAnswer(invocation -> lookTarget.get());
        doAnswer(invocation -> {
            lookTarget.set(null);
            return null;
        }).when(memory).clear(MemoryTypes.LOOK_TARGET);
        when(manager.getEntity(42L)).thenReturn(player);
        when(player.getRuntimeId()).thenReturn(42L);
        when(player.isDead()).thenReturn(false);
        when(player.getLocation()).thenAnswer(invocation -> playerLocation.get());
        when(player.getEyeHeight()).thenReturn(1.6);
        doAnswer(invocation -> {
            lookTarget.set(invocation.getArgument(0));
            return null;
        }).when(sheep).setLookTarget(any());

        var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.SHEEP);
        executor.onStart(sheep);
        for (int tick = 0; tick < 10_000; tick++) {
            executor.execute(sheep);
            if (lookTarget.get() instanceof Vector3d target && target.x() == 7.5 && target.y() == 65.6) {
                break;
            }
        }

        assertTrue(lookTarget.get() instanceof Vector3d);
        var selectedLookTarget = (Vector3d) lookTarget.get();
        assertEquals(7.5, selectedLookTarget.x());
        playerLocation.set(new Location3d(6.5, 64, 0.5, dimension));
        executor.execute(sheep);

        assertSame(selectedLookTarget, lookTarget.get());
        assertEquals(6.5, selectedLookTarget.x());
        assertEquals(65.6, selectedLookTarget.y(), 1.0E-9);

        playerLocation.set(new Location3d(20, 64, 0.5, dimension));
        executor.execute(sheep);
        assertNull(lookTarget.get());
    }

    /**
     * Queries the indexed local physics volume for a non-player living target when the corresponding selection chance wins.
     * The chosen look point uses the target's eye height and does not alter the animal's movement target.
     */
    @Test
    void nearbyLivingEntityCanBeSelectedForLooking() {
        var nearby = mock(EntityLiving.class);
        var dimension = createDimension(List.of(nearby));
        var sheep = createAnimal(dimension);
        when(nearby.isDead()).thenReturn(false);
        when(nearby.getLocation()).thenReturn(new Location3d(0.5, 64, 3.5, dimension));
        when(nearby.getEyeHeight()).thenReturn(1.2);

        var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.SHEEP);
        var target = executor.chooseTarget(sheep, 0.3);

        assertEquals(0.5, target.x());
        assertEquals(65.2, target.y(), 1.0E-9);
        assertEquals(3.5, target.z());
    }

    /**
     * Produces a short random look point within the configured direction radius when no external target is selected.
     * The point stays separate from the animal's movement target and head yaw changes remain the controller's responsibility.
     */
    @Test
    void randomLookFallbackCreatesNearbyDirection() {
        var dimension = createDimension(List.of());
        var sheep = createAnimal(dimension);
        var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.SHEEP);

        var target = executor.chooseTarget(sheep, 0.9);
        double dx = target.x() - sheep.getLocation().x();
        double dy = target.y() - sheep.getLocation().y() - sheep.getEyeHeight();
        double dz = target.z() - sheep.getLocation().z();

        assertEquals(16.0, dx * dx + dy * dy + dz * dz, 1.0E-8);
    }

    /**
     * Keeps every Fox-style random fallback glance at eye height across repeated independent direction samples.
     * Horizontal-only targets must not encode pitch that the look controller could apply to the animal's body.
     */
    @Test
    void horizontalOnlyRandomGlancesNeverChangeTargetHeight() {
        var dimension = createDimension(List.of());
        var fox = createAnimal(dimension);
        var executor = new PassiveAnimalIdleLookExecutor(
                PassiveAnimalIdleLookExecutor.Profile.CHICKEN,
                true
        );
        double eyeHeight = fox.getLocation().y() + fox.getEyeHeight();

        for (int sample = 0; sample < 100; sample++) {
            var target = executor.chooseTarget(fox, 0.9);
            assertEquals(eyeHeight, target.y(), 1.0E-9);
        }
    }

    /**
     * Preserves an existing behavior's look target rather than replacing or clearing shared look memory.
     * The ambient executor must not take ownership while a player-focused behavior is active.
     */
    @Test
    void existingLookTargetRemainsAuthoritative() {
        var dimension = createDimension(List.of());
        var sheep = createAnimal(dimension);
        var memory = sheep.getMemoryStorage();
        var existingTarget = new Vector3d(3, 65, 0);
        when(memory.get(MemoryTypes.LOOK_TARGET)).thenReturn(existingTarget);

        var executor = new PassiveAnimalIdleLookExecutor(PassiveAnimalIdleLookExecutor.Profile.SHEEP);
        executor.onStart(sheep);
        for (int tick = 0; tick < 30; tick++) {
            executor.execute(sheep);
        }
        executor.onInterrupt(sheep);

        verify(sheep, never()).setLookTarget(any());
        verify(memory, never()).clear(MemoryTypes.LOOK_TARGET);
    }

    /**
     * Creates a dimension whose spatial physics query returns only the supplied local candidates.
     */
    private Dimension createDimension(List<? extends Entity> candidates) {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var physics = mock(EntityPhysicsEngine.class);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getPhysicsService()).thenReturn(physics);
        when(manager.getEntity(anyLong())).thenReturn(null);
        List<Entity> indexedCandidates = new ArrayList<>(candidates);
        when(physics.computeCollidingEntities(org.mockito.ArgumentMatchers.any(org.joml.primitives.AABBdc.class)))
                .thenReturn(indexedCandidates);
        return dimension;
    }

    /**
     * Creates an intelligent test animal with a stationary location and empty AI memories.
     */
    private EntityIntelligent createAnimal(Dimension dimension) {
        var animal = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        when(animal.getDimension()).thenReturn(dimension);
        when(animal.getRuntimeId()).thenReturn(1L);
        when(animal.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(animal.getEyeHeight()).thenReturn(1.0);
        when(animal.getMemoryStorage()).thenReturn(memory);
        return animal;
    }
}
