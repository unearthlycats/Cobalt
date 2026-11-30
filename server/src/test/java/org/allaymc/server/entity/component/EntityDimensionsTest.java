package org.allaymc.server.entity.component;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityZombie;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.primitives.AABBdc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * {@code EntityDimensionsTest} verifies that checked-in vanilla bounds replace
 * the generic humanoid fallback for entity creation. It also checks that
 * baby-state scaling and entity-relative placement remain consistent between
 * the physical box and the model scale.
 */
@ExtendWith(AllayTestExtension.class)
class EntityDimensionsTest {

    /**
     * Creates small, standard, and baby-capable entities from registered
     * types. Their pre-spawn local boxes must use species dimensions rather
     * than the generic fallback.
     */
    @Test
    void creationUsesSpeciesDimensions() {
        var dimension = mock(Dimension.class);
        var rabbit = EntityTypes.RABBIT.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var cod = EntityTypes.COD.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var zombie = EntityTypes.ZOMBIE.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var villager = EntityTypes.VILLAGER_V2.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );

        assertDimensions(rabbit.getAABB(), 0.402, 0.5);
        assertDimensions(cod.getAABB(), 0.6, 0.3);
        assertDimensions(zombie.getAABB(), 0.6, 1.9);
        assertDimensions(villager.getAABB(), 0.6, 1.9);
    }

    /**
     * Loads baby zombie, villager, and rabbit NBT, then changes the zombie to
     * adult. Each pre-spawn box must reflect baby scale, and runtime zombie
     * changes must update dimensions too.
     */
    @Test
    void babyScaleMatchesLoadedAndRuntimeState() {
        var baby = (EntityZombie) EntityTypes.ZOMBIE.createEntity(
                EntityInitInfo.builder()
                        .dimension(mock(Dimension.class))
                        .nbt(org.cloudburstmc.nbt.NbtMap.builder().putBoolean("IsBaby", true).build())
                        .build()
        );

        assertEquals(0.5, baby.getScale(), 1.0E-9);
        assertDimensions(baby.getAABB(), 0.3, 0.95);

        var babyVillager = EntityTypes.VILLAGER_V2.createEntity(
                EntityInitInfo.builder()
                        .dimension(mock(Dimension.class))
                        .nbt(org.cloudburstmc.nbt.NbtMap.builder().putBoolean("IsBaby", true).build())
                        .build()
        );
        assertEquals(0.5, babyVillager.getScale(), 1.0E-9);
        assertDimensions(babyVillager.getAABB(), 0.3, 0.95);

        var babyRabbit = EntityTypes.RABBIT.createEntity(
                EntityInitInfo.builder()
                        .dimension(mock(Dimension.class))
                        .nbt(org.cloudburstmc.nbt.NbtMap.builder().putBoolean("IsBaby", true).build())
                        .build()
        );
        assertEquals(0.5, babyRabbit.getScale(), 1.0E-9);
        assertDimensions(babyRabbit.getAABB(), 0.201, 0.25);

        baby.setBaby(false);
        assertEquals(1.0, baby.getScale(), 1.0E-9);
        assertDimensions(baby.getAABB(), 0.6, 1.9);
    }

    /**
     * Places a rabbit from its feet-centered spawn location and verifies its
     * offset box keeps the source's horizontal center and local height.
     */
    @Test
    void offsetBoundsStayAlignedWithEntityPosition() {
        var rabbit = EntityTypes.RABBIT.createEntity(
                EntityInitInfo.builder()
                        .dimension(mock(Dimension.class))
                        .pos(10, 64, 20)
                        .build()
        );
        var box = rabbit.getOffsetAABB();

        assertEquals(9.799, box.minX(), 1.0E-9);
        assertEquals(64.0, box.minY(), 1.0E-9);
        assertEquals(19.799, box.minZ(), 1.0E-9);
        assertEquals(10.201, box.maxX(), 1.0E-9);
        assertEquals(64.5, box.maxY(), 1.0E-9);
        assertEquals(20.201, box.maxZ(), 1.0E-9);
        assertTrue(box.maxX() > box.minX());
    }

    /**
     * Compares independent width and height against the configured species bounds.
     */
    private static void assertDimensions(AABBdc box, double width, double height) {
        assertEquals(width, box.maxX() - box.minX(), 1.0E-6);
        assertEquals(width, box.maxZ() - box.minZ(), 1.0E-6);
        assertEquals(height, box.maxY() - box.minY(), 1.0E-6);
    }
}
