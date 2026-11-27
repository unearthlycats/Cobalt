package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityBabyComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityType;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.physics.EntityPhysicsEngine;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.primitives.AABBdc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * {@code FoxPreySensorTest} verifies the Bedrock prey filter and turtle age and water restrictions.
 */
@ExtendWith(AllayTestExtension.class)
class FoxPreySensorTest {

    /**
     * Selects fish species as prey and accepts only baby turtles outside water.
     * Adult and aquatic turtles must not replace the fox's attack target.
     */
    @Test
    void selectsBedrockPreyAndFiltersTurtles() {
        var fixture = new Fixture();
        var cod = prey(EntityTypes.COD, 10L, fixture.dimension, false, false);
        var salmon = prey(EntityTypes.SALMON, 11L, fixture.dimension, false, false);
        var tropicalFish = prey(EntityTypes.TROPICALFISH, 12L, fixture.dimension, false, false);
        var adultTurtle = prey(EntityTypes.TURTLE, 13L, fixture.dimension, false, false);
        var aquaticBabyTurtle = prey(EntityTypes.TURTLE, 14L, fixture.dimension, true, true);
        var landBabyTurtle = prey(EntityTypes.TURTLE, 15L, fixture.dimension, true, false);
        when(fixture.physics.computeCollidingEntities(any(AABBdc.class)))
                .thenReturn(
                        List.of(cod),
                        List.of(salmon),
                        List.of(tropicalFish),
                        List.of(adultTurtle),
                        List.of(aquaticBabyTurtle),
                        List.of(landBabyTurtle)
                );

        var sensor = new FoxPreySensor();
        for (int scan = 0; scan < 6; scan++) {
            sensor.sense(fixture.fox);
        }

        verify(fixture.memory).put(MemoryTypes.ATTACK_TARGET, 10L);
        verify(fixture.memory).put(MemoryTypes.ATTACK_TARGET, 11L);
        verify(fixture.memory).put(MemoryTypes.ATTACK_TARGET, 12L);
        verify(fixture.memory).put(MemoryTypes.ATTACK_TARGET, 15L);
        verify(fixture.memory, times(2)).put(MemoryTypes.ATTACK_TARGET, null);
    }

    /**
     * Creates one visible prey candidate and configures baby and fluid state for turtles.
     */
    private static EntityLiving prey(
            EntityType<?> type,
            long runtimeId,
            Dimension dimension,
            boolean baby,
            boolean touchingWater
    ) {
        EntityLiving candidate;
        if (type == EntityTypes.TURTLE) {
            candidate = mock(EntityLiving.class, withSettings().extraInterfaces(EntityBabyComponent.class));
            when(((EntityBabyComponent) candidate).isBaby()).thenReturn(baby);
        } else {
            candidate = mock(EntityLiving.class);
        }
        doReturn(type).when(candidate).getEntityType();
        when(candidate.getRuntimeId()).thenReturn(runtimeId);
        when(candidate.getDimension()).thenReturn(dimension);
        when(candidate.getLocation()).thenReturn(new Location3d(2, 0, 0, dimension));
        when(candidate.getEyeHeight()).thenReturn(1.0);
        when(candidate.isDead()).thenReturn(false);
        when(candidate.isTouchingWater()).thenReturn(touchingWater);
        return candidate;
    }

    /**
     * {@code Fixture} groups fox memory and local entity-index dependencies for repeated sensor scans.
     */
    private static class Fixture {
        /**
         * Dimension in which the fox and prey candidates are observed.
         */
        private final Dimension dimension = mock(Dimension.class);
        /**
         * Manager supplying nearby entity queries.
         */
        private final EntityManager manager = mock(EntityManager.class);
        /**
         * Physics index returning each scan's visible candidates.
         */
        private final EntityPhysicsEngine physics = mock(EntityPhysicsEngine.class);
        /**
         * Memory receiving the selected prey runtime ID.
         */
        private final MemoryStorage memory = mock(MemoryStorage.class);
        /**
         * Fox whose position and perception define candidate selection.
         */
        private final EntityIntelligent fox = mock(EntityIntelligent.class);

        /**
         * Connects the fox to mocked dimension, memory, and physics query dependencies.
         */
        private Fixture() {
            when(fox.getDimension()).thenReturn(dimension);
            when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
            when(fox.getEyeHeight()).thenReturn(1.0);
            when(fox.getMemoryStorage()).thenReturn(memory);
            when(dimension.getEntityManager()).thenReturn(manager);
            when(manager.getPhysicsService()).thenReturn(physics);
        }
    }
}
