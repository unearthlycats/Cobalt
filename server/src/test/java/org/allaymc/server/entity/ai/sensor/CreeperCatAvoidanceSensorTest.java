package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.physics.EntityPhysicsEngine;
import org.joml.primitives.AABBdc;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code CreeperCatAvoidanceSensorTest} verifies the feline threat species and the memory used to trigger escape.
 * The tests ensure both Cats and Ocelots can displace fear memory without being confused with attack targets.
 */
class CreeperCatAvoidanceSensorTest {

    /**
     * Selects Cats and Ocelots as separate fear observations through the local physics query.
     * Each scan must write the feline runtime ID to {@code FEAR_TARGET} rather than player attack memory.
     */
    @Test
    void sensesCatsAndOcelotsAsFleeThreats() {
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var physics = mock(EntityPhysicsEngine.class);
        var memory = mock(MemoryStorage.class);
        var creeper = mock(EntityIntelligent.class);
        when(creeper.getDimension()).thenReturn(dimension);
        when(creeper.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(creeper.getEyeHeight()).thenReturn(1.0);
        when(creeper.getMemoryStorage()).thenReturn(memory);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getPhysicsService()).thenReturn(physics);

        var cat = feline(EntityTypes.CAT, 41L, dimension);
        var ocelot = feline(EntityTypes.OCELOT, 42L, dimension);
        when(physics.computeCollidingEntities(any(AABBdc.class))).thenReturn(List.of(cat), List.of(ocelot));

        var sensor = new CreeperCatAvoidanceSensor();
        sensor.sense(creeper);
        sensor.sense(creeper);

        verify(memory).put(MemoryTypes.FEAR_TARGET, 41L);
        verify(memory).put(MemoryTypes.FEAR_TARGET, 42L);
    }

    /**
     * Creates a visible feline candidate inside the Creeper's avoidance range.
     */
    private static EntityLiving feline(
            org.allaymc.api.entity.type.EntityType<?> type,
            long runtimeId,
            Dimension dimension
    ) {
        var feline = mock(EntityLiving.class);
        doReturn(type).when(feline).getEntityType();
        when(feline.getRuntimeId()).thenReturn(runtimeId);
        when(feline.getDimension()).thenReturn(dimension);
        when(feline.getLocation()).thenReturn(new Location3d(2, 0, 0, dimension));
        when(feline.getEyeHeight()).thenReturn(1.0);
        when(feline.isDead()).thenReturn(false);
        return feline;
    }
}
