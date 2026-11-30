package org.allaymc.server.entity.type;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.ai.behavior.BehaviorImpl;
import org.allaymc.server.entity.ai.controller.LookController;
import org.allaymc.server.entity.ai.executor.ZombieIdleLookExecutor;
import org.allaymc.server.entity.ai.executor.ZombieShelterSeekingExecutor;
import org.allaymc.server.entity.ai.executor.MeleeAttackExecutor;
import org.allaymc.server.entity.ai.sensor.NearestVillagerSensor;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * {@code HostileUndeadEntityCreationTest} verifies the new zombie-family entity blueprints.
 */
@ExtendWith(AllayTestExtension.class)
class HostileUndeadEntityCreationTest {

    /**
     * Creates registered zombie-family variants and checks bound AI plus Husk-specific sunlight protection.
     * Distinct groups ensure mutable behavior memories and route state are not shared across created entities.
     */
    @Test
    void zombieVariantsCreateIndependentAiWithCorrectSunlightRules() {
        var dimension = mock(Dimension.class);
        var husk = EntityTypes.HUSK.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var zombieVillager = EntityTypes.ZOMBIE_VILLAGER.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        var zombieVillagerV2 = EntityTypes.ZOMBIE_VILLAGER_V2.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );

        assertNotNull(husk.getBehaviorGroup());
        assertFalse(husk.ignitedBySunlight());
        assertNotNull(zombieVillager.getBehaviorGroup());
        assertTrue(zombieVillager.ignitedBySunlight());
        assertNotNull(zombieVillagerV2.getBehaviorGroup());
        assertTrue(zombieVillagerV2.ignitedBySunlight());
        assertNotSame(husk.getBehaviorGroup(), zombieVillager.getBehaviorGroup());
        assertNotSame(zombieVillager.getBehaviorGroup(), zombieVillagerV2.getBehaviorGroup());
    }

    /**
     * Creates the base zombie and confirms sunlight shelter behavior is
     * registered in its actual behavior group rather than left as an unused executor.
     */
    @Test
    void zombieRegistersShelterSeekingBehavior() {
        var zombie = EntityTypes.ZOMBIE.createEntity(
                EntityInitInfo.builder().dimension(mock(Dimension.class)).build()
        );

        assertTrue(zombie.getBehaviorGroup().getBehaviors().stream()
                .anyMatch(behavior -> behavior instanceof BehaviorImpl implementation &&
                                      implementation.getExecutor() instanceof ZombieShelterSeekingExecutor));
    }

    /**
     * Confirms Zombie look scheduling is registered as an independent core behavior and only one rotation controller owns orientation.
     * The single controller keeps ambient head looks, player tracking, and route-facing body turns from competing.
     */
    @Test
    void zombieRegistersIndependentLookBehaviorAndOneRotationController() {
        var zombie = EntityTypes.ZOMBIE.createEntity(
                EntityInitInfo.builder().dimension(mock(Dimension.class)).build()
        );

        assertTrue(zombie.getBehaviorGroup().getCoreBehaviors().stream()
                .anyMatch(behavior -> behavior instanceof BehaviorImpl implementation &&
                                      implementation.getExecutor() instanceof ZombieIdleLookExecutor));
        assertEquals(1, zombie.getBehaviorGroup().getControllers().stream()
                .filter(LookController.class::isInstance)
                .count());
    }

    /**
     * Registers Villager perception and a melee behavior in the actual zombie-family group.
     * This guards factory wiring in addition to the sensor and memory-driven executor unit tests.
     */
    @Test
    void zombieFamilyRegistersVillagerTargeting() {
        var zombie = EntityTypes.ZOMBIE.createEntity(
                EntityInitInfo.builder().dimension(mock(Dimension.class)).build()
        );
        var group = zombie.getBehaviorGroup();

        assertTrue(group.getSensors().stream().anyMatch(NearestVillagerSensor.class::isInstance));
        assertTrue(group.getBehaviors().stream()
                .anyMatch(behavior -> behavior instanceof BehaviorImpl implementation
                        && implementation.getExecutor() instanceof MeleeAttackExecutor));
    }
}
