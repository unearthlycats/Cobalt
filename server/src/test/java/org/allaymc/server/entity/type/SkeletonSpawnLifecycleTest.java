package org.allaymc.server.entity.type;

import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.WorldViewer;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

/**
 * {@code SkeletonSpawnLifecycleTest} exercises registered skeleton-family blueprints through viewer spawn and despawn.
 * It also checks that ordinary non-container entities retain their separate spawn path.
 */
@ExtendWith(AllayTestExtension.class)
class SkeletonSpawnLifecycleTest {

    /**
     * Creates each skeleton-family type and verifies equipment presentation and removal through {@code spawnTo}.
     * The regression is the entity-object cast performed after its base spawn has already been published.
     */
    @Test
    void skeletonFamilyCreatesSpawnsAndDespawnsWithEquipmentContainers() {
        var dimension = mock(Dimension.class);

        assertSpawnLifecycle(EntityTypes.SKELETON.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()));
        assertSpawnLifecycle(EntityTypes.STRAY.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()));
        assertSpawnLifecycle(EntityTypes.BOGGED.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()));
        assertSpawnLifecycle(EntityTypes.WITHER_SKELETON.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()));
    }

    /**
     * Spawns a sheep through its ordinary base component without adding the equipment contract.
     * This guards against fixing humanlike presentation by making every entity container-capable.
     */
    @Test
    void nonContainerEntityUsesOrdinarySpawnAndDespawnPath() {
        var sheep = EntityTypes.SHEEP.createEntity(
                EntityInitInfo.builder().dimension(mock(Dimension.class)).build());
        var viewer = mock(WorldViewer.class);

        assertFalse(sheep instanceof EntityContainerHolderComponent);
        sheep.spawnTo(viewer);
        sheep.despawnFrom(viewer);

        var calls = inOrder(viewer);
        calls.verify(viewer).viewEntity(sheep);
        calls.verify(viewer).viewEntityState(sheep);
        calls.verify(viewer).removeEntity(sheep);
    }

    /**
     * Drives the humanlike spawn override with a viewer and checks its equipment ordering and cleanup. The hand
     * container must be wired before the viewer receives the entity, and despawn must remove that same entity.
     *
     * @param entity a created skeleton-family entity whose API includes container ownership
     */
    private static <T extends Entity & EntityContainerHolderComponent> void assertSpawnLifecycle(T entity) {
        var viewer = mock(WorldViewer.class);
        assertNotNull(entity.getContainer(ContainerTypes.ENTITY_HAND));

        entity.spawnTo(viewer);
        entity.despawnFrom(viewer);

        InOrder calls = inOrder(viewer);
        calls.verify(viewer).viewEntity(entity);
        calls.verify(viewer).viewEntityState(entity);
        calls.verify(viewer).viewEntityHand(entity);
        calls.verify(viewer).viewEntityOffhand(entity);
        calls.verify(viewer).viewEntityArmors(entity);
        calls.verify(viewer).removeEntity(entity);
    }
}
