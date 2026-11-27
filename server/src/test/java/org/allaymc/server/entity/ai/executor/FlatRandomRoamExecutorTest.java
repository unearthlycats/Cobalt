package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.ai.memory.MemoryStorageImpl;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code FlatRandomRoamExecutorTest} verifies paced destination selection and retention through a complete roaming cycle.
 * The scenarios protect route stability while checking the configured short-to-long distance distribution and idle pauses.
 */
class FlatRandomRoamExecutorTest {

    /**
     * Samples multiple completed trips and confirms distances stay within the short-to-long roaming band.
     * The deterministic entity stream must produce both common short walks and occasional longer walks.
     */
    @Test
    void roamingSelectsShortAndLongDestinationsWithinConfiguredBand() {
        var fixture = createRoamer();
        var executor = fixture.executor();
        executor.onStart(fixture.entity());
        int shortTrips = 0;
        int longTrips = 0;
        var idleIntervals = new HashSet<Integer>();

        for (int trip = 0; trip < 30; trip++) {
            var nextTrip = nextTarget(fixture, executor);
            var target = nextTrip.target();
            idleIntervals.add(nextTrip.waitTicks());
            assertNotNull(target);
            double dx = target.x() - fixture.location().get().x();
            double dz = target.z() - fixture.location().get().z();
            double distance = Math.sqrt(dx * dx + dz * dz);
            assertTrue(distance >= 2.0 && distance < 13.0, "roaming distance was " + distance);
            if (distance < 6.0) {
                shortTrips++;
            } else {
                longTrips++;
            }

            fixture.location().set(new Location3d(target.x(), target.y(), target.z(), fixture.dimension()));
            executor.execute(fixture.entity());
        }

        assertTrue(shortTrips > longTrips, "short walks should be more common than long walks");
        assertTrue(longTrips > 0, "the random sequence should include occasional long walks");
        assertTrue(idleIntervals.size() > 1, "rest durations should vary between trips");
    }

    /**
     * Confirms paced roaming waits before its first trip and after arrival without replacing an active route.
     * A newer ambient look target remains owned by the core behavior when route cleanup begins.
     */
    @Test
    void roamingPausesBetweenTripsAndRetainsActiveDestination() {
        var fixture = createRoamer();
        var executor = fixture.executor();
        executor.onStart(fixture.entity());

        for (int tick = 0; tick < 20; tick++) {
            executor.execute(fixture.entity());
            assertNull(fixture.memory().get(MemoryTypes.MOVE_TARGET));
        }

        var target = nextTarget(fixture, executor).target();
        assertNotNull(target);
        for (int tick = 0; tick < 12; tick++) {
            executor.execute(fixture.entity());
            assertSame(target, fixture.memory().get(MemoryTypes.MOVE_TARGET));
        }
        verify(fixture.behaviorGroup(), times(1)).setRouteUpdateRequired(true);

        var ambientLook = new Vector3d(0, 65, 4);
        fixture.memory().put(MemoryTypes.LOOK_TARGET, ambientLook);
        fixture.location().set(new Location3d(target.x(), target.y(), target.z(), fixture.dimension()));
        executor.execute(fixture.entity());
        assertNull(fixture.memory().get(MemoryTypes.MOVE_TARGET));
        assertSame(ambientLook, fixture.memory().get(MemoryTypes.LOOK_TARGET));
        for (int tick = 0; tick < 20; tick++) {
            executor.execute(fixture.entity());
            assertNull(fixture.memory().get(MemoryTypes.MOVE_TARGET));
        }
    }

    /**
     * Advances the deterministic entity schedule until the roaming executor publishes its next destination.
     * The loop is bounded by the configured one-hundred-tick rest and returns {@code null} if no route intent appears.
     */
    private TimedTarget nextTarget(Fixture fixture, FlatRandomRoamExecutor executor) {
        int elapsedTicks = 0;
        for (int tick = 0; tick <= 100; tick++) {
            var target = fixture.memory().get(MemoryTypes.MOVE_TARGET);
            if (target != null) {
                return new TimedTarget(target, elapsedTicks);
            }
            executor.execute(fixture.entity());
            elapsedTicks++;
        }
        return new TimedTarget(fixture.memory().get(MemoryTypes.MOVE_TARGET), elapsedTicks);
    }

    /**
     * Creates a deterministic Zombie-roaming fixture with real AI memories and mocked route-update ownership.
     * The runtime ID seeds destination pacing so repeated test runs exercise the same range distribution.
     */
    private Fixture createRoamer() {
        var dimension = mock(Dimension.class);
        var entity = mock(EntityIntelligent.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var memory = new MemoryStorageImpl();
        var location = new AtomicReference<>(new Location3d(0.5, 64.0, 0.5, dimension));
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(entity.getRuntimeId()).thenReturn(123L);
        when(entity.getLocation()).thenAnswer(invocation -> location.get());
        when(entity.getMoveTarget()).thenAnswer(invocation -> memory.get(MemoryTypes.MOVE_TARGET));
        when(entity.getLookTarget()).thenAnswer(invocation -> memory.get(MemoryTypes.LOOK_TARGET));
        when(entity.hasMoveDirection()).thenReturn(false);
        doAnswer(invocation -> {
            memory.put(MemoryTypes.MOVE_TARGET, invocation.getArgument(0));
            return null;
        }).when(entity).setMoveTarget(any());
        doAnswer(invocation -> {
            memory.put(MemoryTypes.LOOK_TARGET, invocation.getArgument(0));
            return null;
        }).when(entity).setLookTarget(any());
        return new Fixture(
                entity,
                behaviorGroup,
                dimension,
                memory,
                location,
                new FlatRandomRoamExecutor(0.1f, 12, 100, false, -1, true, 10)
        );
    }

    /**
     * {@code Fixture} groups the mocked entity and route environment with the real memory store and roaming executor.
     *
     * @param entity mocked entity receiving route and look intent
     * @param behaviorGroup mocked route-update owner
     * @param dimension mocked world used by water checks
     * @param memory real store observed by assertions
     * @param location mutable entity location used to simulate arrival
     * @param executor roaming behavior under test
     */
    private record Fixture(
            EntityIntelligent entity,
            BehaviorGroup behaviorGroup,
            Dimension dimension,
            MemoryStorageImpl memory,
            AtomicReference<Location3d> location,
            FlatRandomRoamExecutor executor
    ) {
    }

    /**
     * {@code TimedTarget} pairs one selected destination with the AI ticks spent waiting for it.
     *
     * @param target accepted route destination, or {@code null} if the bounded wait expires
     * @param waitTicks elapsed roaming ticks before selection
     */
    private record TimedTarget(Vector3dc target, int waitTicks) {
    }
}
