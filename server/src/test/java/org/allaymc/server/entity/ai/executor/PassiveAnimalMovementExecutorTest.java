package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockType;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.joml.Vector3dc;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentCaptor.forClass;

/**
 * {@code PassiveAnimalMovementExecutorTest} verifies idle pacing, safe destination selection, and damage-directed escape.
 */
class PassiveAnimalMovementExecutorTest {

    /**
     * Keeps a newly activated sheep idle briefly, then verifies its first selected destination is nearby and standable.
     * A flat support surface makes destination validity deterministic while leaving the randomized distance intact.
     */
    @Test
    void wanderingWaitsThenSelectsNearbySafeDestination() {
        var dimension = mock(Dimension.class);
        var sheep = createAnimal(dimension, true);
        var executor = PassiveAnimalMovementExecutor.wandering(PassiveAnimalMovementExecutor.Profile.SHEEP);
        executor.onStart(sheep);

        for (int tick = 0; tick < 11; tick++) {
            executor.execute(sheep);
        }
        verify(sheep, never()).setMoveTarget(org.mockito.ArgumentMatchers.any());

        for (int tick = 0; tick < 25; tick++) {
            executor.execute(sheep);
        }

        var target = captureTarget(sheep);
        assertNotNull(target);
        double dx = target.x() - sheep.getLocation().x();
        double dz = target.z() - sheep.getLocation().z();
        assertTrue(dx * dx + dz * dz >= 9.0);
        assertTrue(dx * dx + dz * dz <= 30.25);
        verify(sheep, atLeastOnce()).canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(dimension));
    }

    /**
     * Supplies no safe entity-sized standing positions and verifies wandering never publishes an invalid route.
     * Repeated failed selections remain separated by idle retry delays instead of running destination checks every tick.
     */
    @Test
    void wanderingRejectsUnsafeDestinations() {
        var dimension = mock(Dimension.class);
        var sheep = createAnimal(dimension, false);
        var executor = PassiveAnimalMovementExecutor.wandering(PassiveAnimalMovementExecutor.Profile.SHEEP);
        executor.onStart(sheep);

        for (int tick = 0; tick < 240; tick++) {
            executor.execute(sheep);
        }

        verify(sheep, never()).setMoveTarget(org.mockito.ArgumentMatchers.any());
    }

    /**
     * Runs each supported species through its initial pause and verifies the selected destination stays within its own
     * configured band. These bounds distinguish chicken's shorter trips from the broader pig range.
     */
    @Test
    void speciesUseDistinctWanderDistanceBands() {
        var dimension = mock(Dimension.class);
        assertWanderRange(dimension, PassiveAnimalMovementExecutor.Profile.SHEEP, 3.0, 5.5);
        assertWanderRange(dimension, PassiveAnimalMovementExecutor.Profile.COW, 3.0, 6.0);
        assertWanderRange(dimension, PassiveAnimalMovementExecutor.Profile.PIG, 3.5, 6.5);
        assertWanderRange(dimension, PassiveAnimalMovementExecutor.Profile.CHICKEN, 2.5, 4.5);
    }

    /**
     * Runs independently seeded chickens through their first destination choice and confirms some choose a slower
     * local adjustment while others retain ordinary wandering speed.
     */
    @Test
    void chickensUseBothShortAdjustmentsAndOrdinaryWanders() {
        var dimension = mock(Dimension.class);
        boolean foundAdjustment = false;
        boolean foundOrdinaryWander = false;

        for (long runtimeId = 1; runtimeId <= 64; runtimeId++) {
            var chicken = createAnimal(dimension, true, runtimeId);
            var executor = PassiveAnimalMovementExecutor.wandering(PassiveAnimalMovementExecutor.Profile.CHICKEN);
            executor.onStart(chicken);
            for (int tick = 0; tick < 40; tick++) {
                executor.execute(chicken);
            }

            ArgumentCaptor<Float> speedCaptor = forClass(Float.class);
            verify(chicken, atLeastOnce()).setMovementSpeed(speedCaptor.capture());
            var appliedSpeeds = speedCaptor.getAllValues();
            if (appliedSpeeds.size() > 1) {
                float routeSpeed = appliedSpeeds.get(1);
                foundAdjustment |= routeSpeed > 0 && routeSpeed < 0.11f;
                foundOrdinaryWander |= routeSpeed == 0.11f;
            }
        }

        assertTrue(foundAdjustment);
        assertTrue(foundOrdinaryWander);
    }

    /**
     * Places an entity attacker behind a chicken and verifies panic chooses a valid farther destination in the opposite direction.
     * The test exercises the actual move-target memory path without applying or simulating physics motion.
     */
    @Test
    void panicMovesAwayFromEntityAttacker() {
        var dimension = mock(Dimension.class);
        var chicken = createAnimal(dimension, true);
        var attacker = mock(Entity.class);
        when(attacker.getDimension()).thenReturn(dimension);
        when(attacker.getLocation()).thenReturn(new Location3d(-4, 64, 0.5, dimension));
        when(chicken.getLastDamage()).thenReturn(DamageContainer.entityAttack(attacker, 1));
        when(chicken.getLastDamageTime()).thenReturn(20L);
        when(chicken.getTick()).thenReturn(20L);

        var executor = PassiveAnimalMovementExecutor.panic(PassiveAnimalMovementExecutor.Profile.CHICKEN);
        executor.onStart(chicken);

        var target = captureTarget(chicken);
        assertNotNull(target);
        double dx = target.x() - chicken.getLocation().x();
        double dz = target.z() - chicken.getLocation().z();
        assertTrue(dx > 0);
        assertTrue(dx * dx + dz * dz >= 36.0);
        assertTrue(dx * dx + dz * dz <= 81.0);
    }

    /**
     * Ends panic after its bounded recent-damage window and verifies that the executor permits ordinary behavior to resume.
     * The deadline check must terminate recovery even if its route has not produced a movement segment.
     */
    @Test
    void panicExpiresAfterDamageWindow() {
        var dimension = mock(Dimension.class);
        var chicken = createAnimal(dimension, true);
        var attacker = mock(Entity.class);
        when(attacker.getDimension()).thenReturn(dimension);
        when(attacker.getLocation()).thenReturn(new Location3d(-4, 64, 0.5, dimension));
        when(chicken.getLastDamage()).thenReturn(DamageContainer.entityAttack(attacker, 1));
        when(chicken.getLastDamageTime()).thenReturn(20L);
        when(chicken.getTick()).thenReturn(20L);

        var executor = PassiveAnimalMovementExecutor.panic(PassiveAnimalMovementExecutor.Profile.CHICKEN);
        executor.onStart(chicken);
        assertTrue(executor.execute(chicken));

        when(chicken.getTick()).thenReturn(141L);
        assertFalse(executor.execute(chicken));
    }

    /**
     * Creates an intelligent animal with flat stone support and configurable standing clearance.
     */
    private EntityIntelligent createAnimal(Dimension dimension, boolean canStandSafely) {
        return createAnimal(dimension, canStandSafely, 1L);
    }

    /**
     * Creates an intelligent animal with a unique runtime ID for deterministic per-entity AI randomization.
     */
    private EntityIntelligent createAnimal(Dimension dimension, boolean canStandSafely, long runtimeId) {
        var supportState = mock(BlockState.class);
        var supportType = mock(BlockType.class);
        var supportData = mock(BlockStateData.class);
        when(supportState.getBlockType()).thenReturn(supportType);
        when(supportState.getBlockStateData()).thenReturn(supportData);
        when(supportType.hasBlockTag(BlockTags.LAVA)).thenReturn(false);
        when(supportType.hasBlockTag(BlockTags.WATER)).thenReturn(false);
        when(supportData.hasCollision()).thenReturn(false);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt())).thenReturn(supportState);
        var animal = mock(EntityIntelligent.class);
        var group = mock(BehaviorGroup.class);
        var memory = mock(org.allaymc.api.entity.ai.memory.MemoryStorage.class);
        when(animal.getDimension()).thenReturn(dimension);
        when(animal.getRuntimeId()).thenReturn(runtimeId);
        when(animal.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(animal.getBehaviorGroup()).thenReturn(group);
        when(animal.getMemoryStorage()).thenReturn(memory);
        when(animal.canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(dimension))).thenReturn(canStandSafely);
        return animal;
    }

    /**
     * Captures the destination supplied through the entity's normal AI move-target setter.
     */
    private Vector3dc captureTarget(EntityIntelligent animal) {
        var captor = forClass(Vector3dc.class);
        verify(animal).setMoveTarget(captor.capture());
        return captor.getValue();
    }

    /**
     * Starts one species profile and checks its first safe destination against the supplied snapped-radius bounds.
     */
    private void assertWanderRange(
            Dimension dimension, PassiveAnimalMovementExecutor.Profile profile, double minimum, double maximum
    ) {
        var animal = createAnimal(dimension, true);
        var executor = PassiveAnimalMovementExecutor.wandering(profile);
        executor.onStart(animal);
        for (int tick = 0; tick < 43; tick++) {
            executor.execute(animal);
        }

        var target = captureTarget(animal);
        double dx = target.x() - animal.getLocation().x();
        double dz = target.z() - animal.getLocation().z();
        double distanceSquared = dx * dx + dz * dz;
        assertTrue(distanceSquared >= minimum * minimum);
        assertTrue(distanceSquared <= maximum * maximum);
    }
}
