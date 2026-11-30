package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityZombie;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.dimension.DimensionType;
import org.allaymc.api.world.light.LightEngine;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code ZombieShelterSeekingExecutorTest} verifies shelter eligibility,
 * destination stability, environmental termination, and failure recovery.
 */
class ZombieShelterSeekingExecutorTest {

    /**
     * Selects a protected standable block once, then gives up after the
     * unchanged entity makes no route progress toward that retained destination.
     */
    @Test
    void selectsStableShelterAndRejectsStalledRoute() {
        var fixture = createFixture();
        var executor = fixture.executor;

        assertTrue(executor.shouldStart(fixture.zombie));
        executor.onStart(fixture.zombie);
        ArgumentCaptor<Vector3dc> targetCaptor = ArgumentCaptor.forClass(Vector3dc.class);
        verify(fixture.zombie).setMoveTarget(targetCaptor.capture());
        var destination = targetCaptor.getValue();
        assertFalse(fixture.dimension.canPosSeeSky(
                (int) Math.floor(destination.x()),
                (int) Math.floor(destination.y()),
                (int) Math.floor(destination.z())
        ));
        assertTrue(fixture.zombie.canStandSafely(
                destination.x(), destination.y(), destination.z(), fixture.dimension
        ));

        boolean continuing = true;
        for (int tick = 0; tick < 120 && continuing; tick++) {
            continuing = executor.execute(fixture.zombie);
        }

        assertFalse(continuing);
        executor.onStop(fixture.zombie);
        verify(fixture.zombie.getMemoryStorage()).clear(MemoryTypes.MOVE_TARGET);
    }

    /**
     * Ends shelter travel as soon as the entity reaches a location that no
     * longer meets the shared direct-sunlight exposure condition.
     */
    @Test
    void stopsSeekingAfterSunlightExposureEnds() {
        var fixture = createFixture();
        assertTrue(fixture.executor.shouldStart(fixture.zombie));
        fixture.executor.onStart(fixture.zombie);

        fixture.sunlightExposed[0] = false;

        assertFalse(fixture.executor.execute(fixture.zombie));
        fixture.executor.onStop(fixture.zombie);
        verify(fixture.zombie.getMemoryStorage()).clear(MemoryTypes.MOVE_TARGET);
    }

    /**
     * Accepts water as a sunlight refuge even when the candidate remains sky-exposed, without taking look ownership.
     * Water extinguishes the Zombie, so rejecting it solely for open-sky exposure would prevent a valid escape.
     */
    @Test
    void selectsWaterShelterAndLeavesLookStateAlone() {
        var fixture = createFixture();
        when(fixture.dimension.canPosSeeSky(anyInt(), anyInt(), anyInt())).thenReturn(true);
        when(fixture.dimension.getBlockState(0, 64, 1)).thenReturn(BlockTypes.WATER.getDefaultState());

        assertTrue(fixture.executor.shouldStart(fixture.zombie));
        fixture.executor.onStart(fixture.zombie);

        ArgumentCaptor<Vector3dc> targetCaptor = ArgumentCaptor.forClass(Vector3dc.class);
        verify(fixture.zombie).setMoveTarget(targetCaptor.capture());
        assertEquals(0.5, targetCaptor.getValue().x());
        assertEquals(1.5, targetCaptor.getValue().z());
        verify(fixture.zombie, never()).setLookTarget(org.mockito.ArgumentMatchers.any());
    }

    /**
     * Leaves ordinary AI eligible when nearby positions either remain exposed
     * or cannot safely support this entity's collision box.
     */
    @Test
    void doesNotStartWithoutSafeShelter() {
        var fixture = createFixture();
        when(fixture.zombie.canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(fixture.dimension)))
                .thenReturn(false);

        assertFalse(fixture.executor.shouldStart(fixture.zombie));
        verify(fixture.zombie, never()).setMoveTarget(org.mockito.ArgumentMatchers.any());
    }

    /**
     * Creates a sunlight-exposed zombie and a dimension where all other
     * candidate blocks are sheltered and safely standable.
     */
    private static Fixture createFixture() {
        var zombie = mock(EntityZombie.class);
        var dimension = mock(Dimension.class);
        var dimensionType = mock(DimensionType.class);
        var lightEngine = mock(LightEngine.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var memoryStorage = mock(MemoryStorage.class);
        var sunlightExposed = new boolean[]{true};
        when(zombie.isOnFire()).thenReturn(true);
        when(zombie.ignitedBySunlight()).thenReturn(true);
        when(zombie.isTouchingWater()).thenReturn(false);
        when(zombie.isEyesInWater()).thenReturn(false);
        when(zombie.getTick()).thenReturn(10L);
        when(zombie.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(zombie.getDimension()).thenReturn(dimension);
        when(zombie.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(zombie.getMemoryStorage()).thenReturn(memoryStorage);
        when(zombie.canStandSafely(anyDouble(), anyDouble(), anyDouble(), eq(dimension))).thenReturn(true);
        when(dimension.getDimensionType()).thenReturn(dimensionType);
        when(dimensionType.hasSkyLight()).thenReturn(true);
        when(dimension.getLightEngine()).thenReturn(lightEngine);
        when(lightEngine.getInternalSkyLight(anyInt(), anyInt(), anyInt())).thenReturn(15);
        when(dimension.canPosSeeSky(anyInt(), anyInt(), anyInt())).thenAnswer(invocation -> {
            int x = invocation.getArgument(0);
            int y = invocation.getArgument(1);
            int z = invocation.getArgument(2);
            return sunlightExposed[0] && x == 0 && y == 64 && z == 0;
        });
        return new Fixture(zombie, dimension, new ZombieShelterSeekingExecutor(), sunlightExposed);
    }

    /**
     * Holds the mocked world inputs and executor used by one shelter test.
     *
     * @param zombie intelligent undead entity under test
     * @param dimension world dimension containing candidate blocks
     * @param executor stateful shelter behavior under test
     * @param sunlightExposed mutable exposure control for its current position
     */
    private record Fixture(EntityZombie zombie, Dimension dimension, ZombieShelterSeekingExecutor executor,
                           boolean[] sunlightExposed) {
    }
}
