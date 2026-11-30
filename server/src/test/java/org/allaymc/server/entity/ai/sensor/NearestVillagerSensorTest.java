package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code NearestVillagerSensorTest} verifies visible Villager selection and stale-memory clearing.
 * The observation must use the dedicated Villager memory rather than player or retaliation targets.
 */
class NearestVillagerSensorTest {

    /**
     * Selects the nearest registered Villager and clears the memory when the entity manager no longer contains one.
     * This protects both Villager generations from stale route targets after removal.
     */
    @Test
    void selectsNearestVillagerAndClearsMissingTarget() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var zombie = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var villager = mock(EntityLiving.class);
        when(zombie.getDimension()).thenReturn(dimension);
        when(zombie.getLocation()).thenReturn(new Location3d(0, 64, 0, dimension));
        when(zombie.getEyeHeight()).thenReturn(1.6);
        when(zombie.getMemoryStorage()).thenReturn(memory);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntities()).thenReturn(Map.<Long, Entity>of(42L, villager), Map.of());
        doReturn(EntityTypes.VILLAGER_V2).when(villager).getEntityType();
        when(villager.getDimension()).thenReturn(dimension);
        when(villager.getLocation()).thenReturn(new Location3d(3, 64, 0, dimension));
        when(villager.getEyeHeight()).thenReturn(1.6);
        when(villager.getRuntimeId()).thenReturn(42L);
        when(villager.isDead()).thenReturn(false);

        var sensor = new NearestVillagerSensor(40, 10);
        sensor.sense(zombie);
        sensor.sense(zombie);

        verify(memory).put(MemoryTypes.NEAREST_VILLAGER, 42L);
        verify(memory).put(MemoryTypes.NEAREST_VILLAGER, null);
    }
}
