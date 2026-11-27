package org.allaymc.server.entity.type;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityType;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.ai.behavior.BehaviorImpl;
import org.allaymc.server.entity.ai.behaviorgroup.BehaviorGroupImpl;
import org.allaymc.server.entity.ai.executor.CreeperFuseExecutor;
import org.allaymc.server.entity.ai.executor.FleeFromEntityExecutor;
import org.allaymc.server.entity.ai.executor.EndermanAngerMetadataExecutor;
import org.allaymc.server.entity.ai.executor.EndermanDamageTeleportExecutor;
import org.allaymc.server.entity.ai.executor.FoxPounceExecutor;
import org.allaymc.server.entity.ai.executor.GoatRamExecutor;
import org.allaymc.server.entity.ai.executor.MeleeAttackExecutor;
import org.allaymc.server.entity.ai.executor.TameableOwnerFollowExecutor;
import org.allaymc.server.entity.ai.sensor.CreeperCatAvoidanceSensor;
import org.allaymc.server.entity.ai.sensor.CatTemptationSensor;
import org.allaymc.server.entity.ai.sensor.EndermanGazeSensor;
import org.allaymc.server.entity.ai.sensor.FoxPreySensor;
import org.allaymc.server.entity.ai.sensor.OcelotPlayerAvoidanceSensor;
import org.allaymc.server.entity.ai.sensor.GoatRamTargetSensor;
import org.allaymc.server.entity.ai.sensor.NearestCombatPlayerSensor;
import org.allaymc.server.entity.ai.sensor.TameableOwnerSensor;
import org.allaymc.server.entity.ai.sensor.WolfTargetSensor;
import org.allaymc.server.entity.ai.sensor.NearestPlayerSensor;
import org.allaymc.server.entity.ai.controller.SpatialController;
import org.allaymc.server.entity.ai.controller.WalkController;
import org.allaymc.server.entity.ai.executor.SpatialRandomRoamExecutor;
import org.allaymc.server.entity.ai.executor.GuardianLaserExecutor;
import org.allaymc.server.entity.ai.executor.BatRestExecutor;
import org.allaymc.server.entity.ai.executor.SkeletonRangedAttackExecutor;
import org.allaymc.server.entity.ai.route.finder.SpaceAStarRouteFinder;
import org.allaymc.server.entity.ai.route.posevaluator.AquaticPosEvaluator;
import org.allaymc.server.entity.ai.route.posevaluator.AerialPosEvaluator;
import org.allaymc.server.entity.component.EntityAIComponentImpl;
import org.allaymc.server.entity.component.EntityHeadYawComponentImpl;
import org.allaymc.server.entity.impl.EntityImpl;
import org.allaymc.testutils.AllayTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * {@code AmbientLandMobTypeFactoryTest} creates registered generic land-mob types through blueprints and verifies
 * their composed runtime capabilities. It protects default registration from reverting these mobs to inert entity
 * factories without changing specialized entity registrations.
 */
@ExtendWith(AllayTestExtension.class)
class AmbientLandMobTypeFactoryTest {

    /**
     * Creates an iron golem through the registered entity type. Its maximum and current health must both begin at the
     * configured full value.
     */
    @Test
    void ironGolemSpawnsAtFullHealth() {
        var golem = createIntelligent(EntityTypes.IRON_GOLEM, mock(Dimension.class));
        var living = assertInstanceOf(EntityLiving.class, golem);

        assertEquals(100.0f, living.getMaxHealth(), 0.0f);
        assertEquals(100.0f, living.getHealth(), 0.0f);
    }

    /**
     * Creates every ambient land-mob type through {@code EntityType.createEntity}.
     * Each result must expose living movement, a bound behavior group, and independent head rotation.
     */
    @Test
    void genericLandMobDefaultsCreateWithLivingAiAndHeadYaw() {
        var dimension = mock(Dimension.class);
        for (EntityType<Entity> type : ambientLandMobTypes()) {
            var entity = type.createEntity(EntityInitInfo.builder().dimension(dimension).build());

            var intelligent = assertInstanceOf(EntityIntelligent.class, entity);
            assertInstanceOf(EntityHeadYawComponent.class, entity);
            assertInstanceOf(EntityHeadYawComponentImpl.class,
                    ((EntityImpl) entity).getComponent(EntityHeadYawComponentImpl.class));
            assertNotNull(((EntityImpl) entity).getComponent(EntityAIComponentImpl.class));
            assertNotNull(intelligent.getBehaviorGroup());
            assertTrue(((EntityLiving) entity).getMaxHealth() > 0);
        }
    }

    /**
     * Creates aquatic and aerial spatial types through the shared factory.
     * Both domains must receive living, AI, head-yaw, 3D roaming, a spatial
     * route finder, and a spatial controller without replacing typed entities.
     */
    @Test
    void spatialMobProfilesCreateWith3DNavigationComponents() {
        var dimension = mock(Dimension.class);
        var aquatic = EntityTypes.COD
                .createEntity(EntityInitInfo.builder().dimension(dimension).build());
        assertInstanceOf(EntityIntelligent.class, aquatic);
        assertInstanceOf(EntityHeadYawComponent.class, aquatic);
        var aquaticGroup = (BehaviorGroupImpl) ((EntityIntelligent) aquatic).getBehaviorGroup();
        assertTrue(aquaticGroup.getRouteFinder() instanceof SpaceAStarRouteFinder);
        assertTrue(aquaticGroup.getControllers().stream().anyMatch(SpatialController.class::isInstance));
        assertTrue(aquaticGroup.getBehaviors().stream()
                .filter(BehaviorImpl.class::isInstance)
                .map(BehaviorImpl.class::cast)
                .anyMatch(behavior -> behavior.getExecutor() instanceof SpatialRandomRoamExecutor));

        var aerial = EntityTypes.BAT
                .createEntity(EntityInitInfo.builder().dimension(dimension).build());
        assertInstanceOf(EntityIntelligent.class, aerial);
        var aerialGroup = (BehaviorGroupImpl) ((EntityIntelligent) aerial).getBehaviorGroup();
        assertTrue(aerialGroup.getRouteFinder() instanceof SpaceAStarRouteFinder);
        assertTrue(aerialGroup.getControllers().stream().anyMatch(SpatialController.class::isInstance));
    }

    /**
     * Creates specialized entity types and verifies their dedicated sensors and executors are registered alongside
     * ambient roaming. This protects species-specific behavior from leaking into unrelated generic land mobs.
     */
    @Test
    void specializedMobProfilesInstallSpeciesBehaviors() {
        var dimension = mock(Dimension.class);

        var enderman = createIntelligent(EntityTypes.ENDERMAN, dimension);
        assertTrue(hasSensor(enderman, EndermanGazeSensor.class));
        assertTrue(hasCoreExecutor(enderman, EndermanAngerMetadataExecutor.class));
        assertTrue(hasCoreExecutor(enderman, EndermanDamageTeleportExecutor.class));
        assertTrue(hasExecutor(enderman, MeleeAttackExecutor.class));

        var creeper = createIntelligent(EntityTypes.CREEPER, dimension);
        assertTrue(hasSensor(creeper, CreeperCatAvoidanceSensor.class));
        assertTrue(hasExecutor(creeper, FleeFromEntityExecutor.class));
        assertTrue(hasSensor(creeper, NearestCombatPlayerSensor.class));
        assertTrue(hasExecutor(creeper, CreeperFuseExecutor.class));

        var fox = createIntelligent(EntityTypes.FOX, dimension);
        assertTrue(hasSensor(fox, FoxPreySensor.class));
        assertTrue(hasExecutor(fox, FoxPounceExecutor.class));

        var goat = createIntelligent(EntityTypes.GOAT, dimension);
        assertTrue(hasSensor(goat, GoatRamTargetSensor.class));
        assertTrue(hasExecutor(goat, GoatRamExecutor.class));

        var wolf = createIntelligent(EntityTypes.WOLF, dimension);
        assertTrue(hasSensor(wolf, TameableOwnerSensor.class));
        assertTrue(hasSensor(wolf, WolfTargetSensor.class));
        assertTrue(hasExecutor(wolf, TameableOwnerFollowExecutor.class));

        var cat = createIntelligent(EntityTypes.CAT, dimension);
        assertTrue(hasSensor(cat, TameableOwnerSensor.class));
        assertTrue(hasSensor(cat, CatTemptationSensor.class));
        assertFalse(hasSensor(cat, CreeperCatAvoidanceSensor.class));
        assertFalse(hasExecutor(cat, FleeFromEntityExecutor.class));

        var ocelot = createIntelligent(EntityTypes.OCELOT, dimension);
        assertTrue(hasSensor(ocelot, OcelotPlayerAvoidanceSensor.class));
        assertTrue(hasExecutor(ocelot, FleeFromEntityExecutor.class));

        var guardian = createIntelligent(EntityTypes.GUARDIAN, dimension);
        assertTrue(hasSensor(guardian, NearestCombatPlayerSensor.class));
        assertTrue(hasExecutor(guardian, GuardianLaserExecutor.class));

        var elderGuardian = createIntelligent(EntityTypes.ELDER_GUARDIAN, dimension);
        assertTrue(hasSensor(elderGuardian, NearestCombatPlayerSensor.class));
        assertTrue(hasExecutor(elderGuardian, GuardianLaserExecutor.class));

        var bat = createIntelligent(EntityTypes.BAT, dimension);
        assertTrue(hasSensor(bat, NearestPlayerSensor.class));
        assertTrue(hasExecutor(bat, BatRestExecutor.class));

        var skeleton = createIntelligent(EntityTypes.SKELETON, dimension);
        assertTrue(hasSensor(skeleton, NearestCombatPlayerSensor.class));
        assertTrue(hasExecutor(skeleton, SkeletonRangedAttackExecutor.class));
        var stray = createIntelligent(EntityTypes.STRAY, dimension);
        assertTrue(hasExecutor(stray, SkeletonRangedAttackExecutor.class));
        var bogged = createIntelligent(EntityTypes.BOGGED, dimension);
        assertTrue(hasExecutor(bogged, SkeletonRangedAttackExecutor.class));
        var witherSkeleton = createIntelligent(EntityTypes.WITHER_SKELETON, dimension);
        assertTrue(hasExecutor(witherSkeleton, SkeletonRangedAttackExecutor.class));
    }

    /**
     * Fox pounces and goat rams apply species-owned jump or charge motion. Their registered behavior claims must
     * therefore block unrelated controller-generated obstacle jumps.
     */
    @Test
    void leapAndRamBehaviorsClaimJumpControl() {
        var dimension = mock(Dimension.class);
        var fox = createIntelligent(EntityTypes.FOX, dimension);
        var goat = createIntelligent(EntityTypes.GOAT, dimension);

        assertTrue(hasExecutorControl(fox, FoxPounceExecutor.class, BehaviorControl.JUMP));
        assertTrue(hasExecutorControl(goat, GoatRamExecutor.class, BehaviorControl.JUMP));
    }

    /**
     * Creates one intelligent runtime entity from a registered type for inspecting its compiled behavior group.
     */
    private static EntityIntelligent createIntelligent(EntityType<? extends Entity> type, Dimension dimension) {
        return (EntityIntelligent) type.createEntity(EntityInitInfo.builder().dimension(dimension).build());
    }

    /**
     * Returns whether the compiled group contains a sensor of the requested type.
     */
    private static boolean hasSensor(EntityIntelligent entity, Class<?> sensorType) {
        var group = (BehaviorGroupImpl) entity.getBehaviorGroup();
        return group.getSensors().stream().anyMatch(sensorType::isInstance);
    }

    /**
     * Returns whether the compiled group contains an executor of the requested type.
     */
    private static boolean hasExecutor(EntityIntelligent entity, Class<?> executorType) {
        var group = (BehaviorGroupImpl) entity.getBehaviorGroup();
        return group.getBehaviors().stream()
                .filter(BehaviorImpl.class::isInstance)
                .map(BehaviorImpl.class::cast)
                .anyMatch(behavior -> executorType.isInstance(behavior.getExecutor()));
    }

    /**
     * Returns whether a registered executor claims the requested scheduler control.
     */
    private static boolean hasExecutorControl(
            EntityIntelligent entity,
            Class<?> executorType,
            BehaviorControl control
    ) {
        var group = (BehaviorGroupImpl) entity.getBehaviorGroup();
        return group.getBehaviors().stream()
                .filter(BehaviorImpl.class::isInstance)
                .map(BehaviorImpl.class::cast)
                .anyMatch(behavior -> executorType.isInstance(behavior.getExecutor())
                        && behavior.getControls().contains(control));
    }

    /**
     * Returns whether the compiled group contains a core executor that runs independently of ordinary priorities.
     */
    private static boolean hasCoreExecutor(EntityIntelligent entity, Class<?> executorType) {
        var group = (BehaviorGroupImpl) entity.getBehaviorGroup();
        return group.getCoreBehaviors().stream()
                .filter(BehaviorImpl.class::isInstance)
                .map(BehaviorImpl.class::cast)
                .anyMatch(behavior -> executorType.isInstance(behavior.getExecutor()));
    }

    /**
     * Returns the generic land-mob types assigned ambient behavior by the default initializer.
     */
    private static List<EntityType<Entity>> ambientLandMobTypes() {
        return List.of(
                EntityTypes.ARMADILLO,
                EntityTypes.CAT,
                EntityTypes.FOX,
                EntityTypes.MOOSHROOM,
                EntityTypes.OCELOT,
                EntityTypes.RABBIT,
                EntityTypes.SNIFFER,
                EntityTypes.ENDERMAN,
                EntityTypes.GOAT,
                EntityTypes.PANDA,
                EntityTypes.PIGLIN,
                EntityTypes.POLAR_BEAR,
                EntityTypes.SPIDER,
                EntityTypes.WOLF,
                EntityTypes.CAMEL_HUSK,
                EntityTypes.CAVE_SPIDER,
                EntityTypes.CREEPER,
                EntityTypes.ENDERMITE,
                EntityTypes.EVOCATION_ILLAGER,
                EntityTypes.HOGLIN,
                EntityTypes.PARCHED,
                EntityTypes.PIGLIN_BRUTE,
                EntityTypes.PILLAGER,
                EntityTypes.RAVAGER,
                EntityTypes.SILVERFISH,
                EntityTypes.VINDICATOR,
                EntityTypes.WITCH,
                EntityTypes.COPPER_GOLEM,
                EntityTypes.IRON_GOLEM,
                EntityTypes.SNOW_GOLEM,
                EntityTypes.VILLAGER,
                EntityTypes.WANDERING_TRADER
        );
    }
}
