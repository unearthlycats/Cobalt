package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityAnimal;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.type.EntityType;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.physics.EntityPhysicsEngine;
import org.joml.primitives.AABBdc;
import org.allaymc.server.entity.ai.memory.MemoryStorageImpl;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * {@code EntityBreedingExecutorTest} verifies single-owner offspring creation under concurrent partner ticks and
 * confirms that unsuccessful partner discovery produces no spawn request. Its barrier coordinates both executor
 * searches so the regression test deterministically exercises the former reciprocal-claim interleaving.
 */
class EntityBreedingExecutorTest {

    /**
     * Starts both partners together at the spouse-search boundary and verifies one entity factory call and one manager
     * addition. The barrier makes reciprocal discovery overlap deterministically rather than relying on thread timing.
     */
    @Test
    void concurrentPairCreatesExactlyOneOffspring() throws Exception {
        var fixture = createPairFixture();
        var barrier = new CyclicBarrier(2);
        var lowIdExecutor = new SynchronizedBreedingExecutor(barrier);
        var highIdExecutor = new SynchronizedBreedingExecutor(barrier);
        lowIdExecutor.onStart(fixture.lowIdEntity);
        highIdExecutor.onStart(fixture.highIdEntity);
        var workers = Executors.newFixedThreadPool(2);

        try {
            var lowResult = workers.submit(() -> lowIdExecutor.execute(fixture.lowIdEntity));
            var highResult = workers.submit(() -> highIdExecutor.execute(fixture.highIdEntity));
            assertFalse(lowResult.get(5, TimeUnit.SECONDS));
            assertTrue(highResult.get(5, TimeUnit.SECONDS));
        } finally {
            workers.shutdownNow();
        }

        verify(fixture.entityType, times(1)).createEntity(any(EntityInitInfo.class));
        verify(fixture.entityManager, times(1)).addEntity(fixture.baby);
        verify((EntityAnimal) fixture.baby).setBaby(true);
        assertEquals(-1L, fixture.babyMemory.get(MemoryTypes.LAST_IN_LOVE_TIME));
    }

    /**
     * Gives one in-love animal no eligible same-type partner and confirms the executor neither creates nor inserts offspring
     * during that attempt.
     */
    @Test
    void unsuccessfulBreedingAttemptCreatesNoOffspring() {
        var fixture = createPairFixture();
        when(fixture.physics.computeCollidingEntities(any(AABBdc.class))).thenReturn(List.of(fixture.lowIdEntity));
        var executor = new EntityBreedingExecutor(1, 0.2f);
        executor.onStart(fixture.lowIdEntity);

        assertTrue(executor.execute(fixture.lowIdEntity));

        verify(fixture.entityType, times(0)).createEntity(any(EntityInitInfo.class));
        verify(fixture.entityManager, times(0)).addEntity(any(Entity.class));
    }

    /**
     * Gives a baby an in-love adult candidate and confirms the baby cannot initiate a successful breeding operation.
     * This guards validation independently from the no-partner case.
     */
    @Test
    void babyCannotInitiateBreeding() {
        var fixture = createPairFixture();
        when(((EntityAnimal) fixture.lowIdEntity).isBaby()).thenReturn(true);
        var executor = new EntityBreedingExecutor(1, 0.2f);
        executor.onStart(fixture.lowIdEntity);

        assertTrue(executor.execute(fixture.lowIdEntity));

        verify(fixture.entityType, times(0)).createEntity(any(EntityInitInfo.class));
        verify(fixture.entityManager, times(0)).addEntity(any(Entity.class));
    }

    /**
     * Excludes a baby from an adult's nearby candidate set and verifies no factory or manager call occurs.
     * Candidate-side baby validation prevents an adult from claiming an ineligible partner.
     */
    @Test
    void babyCannotBeBreedingCandidate() {
        var fixture = createPairFixture();
        when(((EntityAnimal) fixture.highIdEntity).isBaby()).thenReturn(true);
        var executor = new EntityBreedingExecutor(1, 0.2f);
        executor.onStart(fixture.lowIdEntity);

        assertTrue(executor.execute(fixture.lowIdEntity));

        verify(fixture.entityType, times(0)).createEntity(any(EntityInitInfo.class));
        verify(fixture.entityManager, times(0)).addEntity(any(Entity.class));
    }

    /**
     * Creates two nearby in-love entities with isolated memories and a factory-backed offspring mock.
     */
    private PairFixture createPairFixture() {
        var dimension = mock(Dimension.class);
        var entityManager = mock(EntityManager.class);
        var physics = mock(EntityPhysicsEngine.class);
        EntityType<?> entityType = mock(EntityType.class);
        var lowIdEntity = createParent(dimension, entityManager, entityType, 1L, 0.5);
        var highIdEntity = createParent(dimension, entityManager, entityType, 2L, 0.75);
        var baby = mock(EntityIntelligent.class, withSettings().extraInterfaces(EntityAnimal.class));
        var babyMemory = new MemoryStorageImpl();
        when(dimension.getEntityManager()).thenReturn(entityManager);
        when(entityManager.getPhysicsService()).thenReturn(physics);
        when(physics.computeCollidingEntities(any(AABBdc.class))).thenReturn(List.of(lowIdEntity, highIdEntity));
        when(entityManager.getEntity(1L)).thenReturn(lowIdEntity);
        when(entityManager.getEntity(2L)).thenReturn(highIdEntity);
        when(baby.getMemoryStorage()).thenReturn(babyMemory);
        when(baby.getTick()).thenReturn(0L);
        doReturn(baby).when(entityType).createEntity(any(EntityInitInfo.class));

        return new PairFixture(entityManager, physics, entityType, lowIdEntity, highIdEntity, baby, babyMemory);
    }

    /**
     * Creates an in-love intelligent parent with its own concurrent memory storage and route group.
     */
    private EntityIntelligent createParent(
            Dimension dimension, EntityManager entityManager, EntityType<?> entityType, long runtimeId, double x
    ) {
        var entity = mock(EntityIntelligent.class, withSettings().extraInterfaces(EntityAnimal.class));
        var memory = new MemoryStorageImpl();
        var group = mock(BehaviorGroup.class);
        memory.put(MemoryTypes.IS_IN_LOVE, true);
        when(entity.getRuntimeId()).thenReturn(runtimeId);
        doReturn(entityType).when(entity).getEntityType();
        when(entity.getDimension()).thenReturn(dimension);
        when(entity.getLocation()).thenReturn(new Location3d(x, 64, 0.5, dimension));
        when(entity.getEyeHeight()).thenReturn(1.0);
        when(entity.getMemoryStorage()).thenReturn(memory);
        when(entity.getBehaviorGroup()).thenReturn(group);
        when(((EntityAnimal) entity).isBaby()).thenReturn(false);
        when(entityManager.getEntity(runtimeId)).thenReturn(entity);
        return entity;
    }

    /**
     * Holds both executors after discovery so the test exercises the same overlapping candidate view.
     */
    private static final class SynchronizedBreedingExecutor extends EntityBreedingExecutor {
        /**
         * Synchronizes both candidate discoveries before either executor claims spouse memories.
         */
        private final CyclicBarrier discoveryBarrier;

        /**
         * Creates an executor that waits for its peer after each spouse search.
         */
        private SynchronizedBreedingExecutor(CyclicBarrier discoveryBarrier) {
            super(1, 0.2f);
            this.discoveryBarrier = discoveryBarrier;
        }

        /**
         * Returns the production candidate after both AI threads have completed discovery. The barrier preserves the
         * simultaneous unclaimed view that previously let reciprocal executors both become initiators. The bounded
         * wait fails the test instead of leaving a worker blocked when the production search path changes. It returns
         * the candidate chosen by production eligibility checks, leaving claim ordering and offspring ownership to the
         * executor implementation under test.
         *
         * @throws IllegalStateException if concurrent discovery does not reach the barrier
         */
        @Override
        protected EntityIntelligent findSpouse(EntityIntelligent entity) {
            var candidate = super.findSpouse(entity);
            try {
                discoveryBarrier.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Partner discovery was interrupted", exception);
            } catch (BrokenBarrierException | TimeoutException exception) {
                throw new IllegalStateException("Partner discovery did not overlap", exception);
            }
            return candidate;
        }
    }

    /**
     * Retains the shared mocks needed to verify exactly-once offspring publication.
     *
     * @param entityManager mocked manager that receives offspring
     * @param physics indexed candidate provider used by partner discovery
     * @param entityType mocked factory shared by both parents
     * @param lowIdEntity designated offspring-creating participant
     * @param highIdEntity reciprocal participant that only follows
     * @param baby unspawned factory result
     * @param babyMemory independent AI memory storage for the offspring
     */
    private record PairFixture(
            EntityManager entityManager,
            EntityPhysicsEngine physics,
            EntityType<?> entityType,
            EntityIntelligent lowIdEntity,
            EntityIntelligent highIdEntity,
            Entity baby,
            MemoryStorageImpl babyMemory
    ) {
    }
}
