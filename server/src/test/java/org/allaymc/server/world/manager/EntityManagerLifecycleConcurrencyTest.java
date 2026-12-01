package org.allaymc.server.world.manager;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.EntityState;
import org.allaymc.api.entity.interfaces.EntitySheep;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.eventbus.EventHandler;
import org.allaymc.api.eventbus.event.entity.EntitySpawnEvent;
import org.allaymc.api.server.Server;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.dimension.DimensionTypes;
import org.allaymc.api.world.manager.ChunkManager;
import org.allaymc.api.world.storage.WorldStorage;
import org.allaymc.server.concurrent.ThreadGuard;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code EntityManagerLifecycleConcurrencyTest} verifies FIFO ordering of rapid
 * entity addition and removal requests and reentrant spawn-event removals on
 * {@link AllayEntityManager}.
 *
 * @author daoge_cmd
 */
@ExtendWith(AllayTestExtension.class)
class EntityManagerLifecycleConcurrencyTest {

    /**
     * Queues {@code addEntity} followed immediately by {@code removeEntity}
     * before the dimension mailbox drains. Both callbacks must run in FIFO
     * order and leave zero ghost entities in {@link AllayEntityManager#getEntities()}.
     */
    @Test
    void rapidAddThenRemoveWhileSpawnedLaterLeavesNoGhostEntity() {
        Dimension dimension = createMockDimension();
        WorldStorage storage = mock(WorldStorage.class);
        AllayEntityManager manager = new AllayEntityManager(dimension, storage);

        EntitySheep sheep = EntityTypes.SHEEP.createEntity(
                EntityInitInfo.builder().pos(0, 64, 0).dimension(dimension).build()
        );
        List<String> callbackOrder = new ArrayList<>();

        manager.addEntity(sheep, () -> callbackOrder.add("added"));
        assertEquals(EntityState.SPAWNED_LATER, sheep.getState());

        // Remove immediately while sheep is still in SPAWNED_LATER before idle drains
        // the mailbox, modeling a rapid join-and-quit or instant despawn request.
        manager.removeEntity(sheep, () -> callbackOrder.add("removed"));

        ThreadGuard.runWithDimension(dimension, manager::idle);

        assertEquals(List.of("added", "removed"), callbackOrder);
        assertEquals(EntityState.DESPAWNED, sheep.getState());
        assertTrue(manager.getEntities().isEmpty());
    }

    /**
     * Calls {@link AllayEntityManager#removeEntity(Entity)} reentrantly from an
     * {@link EntitySpawnEvent} listener while the entity is still transitioning
     * out of {@code SPAWNED_LATER}. Draining the shared mailbox must finish the
     * queued removal right after addition completes instead of stranding the entity.
     */
    @Test
    void reentrantRemoveDuringEntitySpawnEventCleansUpEntity() {
        Dimension dimension = createMockDimension();
        WorldStorage storage = mock(WorldStorage.class);
        AllayEntityManager manager = new AllayEntityManager(dimension, storage);

        EntitySheep sheep = EntityTypes.SHEEP.createEntity(
                EntityInitInfo.builder().pos(4, 64, 4).dimension(dimension).build()
        );
        SpawnRemoveListener listener = new SpawnRemoveListener(sheep, manager);

        Server.getInstance().getEventBus().registerListener(listener);
        try {
            manager.addEntity(sheep);
            ThreadGuard.runWithDimension(dimension, manager::idle);

            assertEquals(EntityState.DESPAWNED, sheep.getState());
            assertNull(manager.getEntity(sheep.getRuntimeId()));
            assertTrue(manager.getEntities().isEmpty());
        } finally {
            Server.getInstance().getEventBus().unregisterListener(listener);
        }
    }

    /**
     * Attempts an entity addition after shutdown has selected persistent entities
     * but before its final mailbox drain. Shutdown must reject it so the entity
     * cannot become live after persistence has completed.
     */
    @Test
    void shutdownRejectsAdditionsAfterPersistenceSelection() {
        Dimension dimension = createMockDimension();
        WorldStorage storage = mock(WorldStorage.class);
        EntitySheep lateSheep = EntityTypes.SHEEP.createEntity(
                EntityInitInfo.builder().pos(8, 64, 8).dimension(dimension).build()
        );
        LateSpawnManager manager = new LateSpawnManager(dimension, storage, lateSheep);

        ThreadGuard.runWithDimension(dimension, manager::shutdown);

        assertEquals(EntityState.DESPAWNED, lateSheep.getState());
        assertNull(manager.getEntity(lateSheep.getRuntimeId()));
        assertTrue(manager.getEntities().isEmpty());
    }

    /**
     * Creates a mock overworld dimension backed by an empty mock chunk manager
     * for isolated entity lifecycle tests.
     */
    private static Dimension createMockDimension() {
        Dimension dimension = mock(Dimension.class);
        ChunkManager chunkManager = mock(ChunkManager.class);
        when(dimension.getDimensionType()).thenReturn(DimensionTypes.OVERWORLD);
        when(dimension.getChunkManager()).thenReturn(chunkManager);
        return dimension;
    }

    /**
     * {@code LateSpawnManager} injects one competing addition after shutdown's
     * persistence selection to verify that spawn admission has already closed.
     */
    private static final class LateSpawnManager extends AllayEntityManager {
        private final Entity entityToAdd; // entity submitted after persistence selection

        /**
         * Creates a manager that attempts to add {@code entityToAdd} during shutdown.
         */
        private LateSpawnManager(Dimension dimension, WorldStorage storage, Entity entityToAdd) {
            super(dimension, storage);
            this.entityToAdd = entityToAdd;
        }

        /**
         * Saves normally, then submits the late entity before shutdown drains its
         * final queue. The ordering reproduces a producer racing the persistence
         * snapshot while keeping the test deterministic.
         */
        @Override
        protected void removeAndSaveEntitiesIf(Predicate<Entity> predicate, boolean asyncWrite) {
            super.removeAndSaveEntitiesIf(predicate, asyncWrite);
            addEntity(entityToAdd);
        }
    }

    /**
     * {@code SpawnRemoveListener} is a public event listener that removes a
     * target entity reentrantly as soon as its {@link EntitySpawnEvent} fires.
     */
    public static final class SpawnRemoveListener {
        private final Entity target; // entity targeted for immediate removal on spawn
        private final AllayEntityManager manager; // manager receiving the reentrant removal request

        /**
         * Creates a listener targeting {@code target} on {@code manager}.
         */
        public SpawnRemoveListener(Entity target, AllayEntityManager manager) {
            this.target = target;
            this.manager = manager;
        }

        /**
         * Requests removal of {@code target} during {@link EntitySpawnEvent}
         * before {@code addEntityImmediately} sets {@code EntityState.ALIVE}.
         */
        @EventHandler
        public void onEntitySpawn(EntitySpawnEvent event) {
            if (event.getEntity() == target) {
                manager.removeEntity(target);
            }
        }
    }
}
