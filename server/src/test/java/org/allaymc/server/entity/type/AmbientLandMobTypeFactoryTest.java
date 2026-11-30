package org.allaymc.server.entity.type;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPhantom;
import org.allaymc.api.entity.type.EntityType;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.ai.behavior.BehaviorImpl;
import org.allaymc.server.entity.ai.behaviorgroup.BehaviorGroupImpl;
import org.allaymc.server.entity.ai.controller.LookController;
import org.allaymc.server.entity.ai.executor.CreeperFuseExecutor;
import org.allaymc.server.entity.ai.executor.FleeFromEntityExecutor;
import org.allaymc.server.entity.ai.executor.FollowEntityExecutor;
import org.allaymc.server.entity.ai.executor.EndermanAngerMetadataExecutor;
import org.allaymc.server.entity.ai.executor.EndermanDamageTeleportExecutor;
import org.allaymc.server.entity.ai.executor.FoxPounceExecutor;
import org.allaymc.server.entity.ai.executor.GoatRamExecutor;
import org.allaymc.server.entity.ai.executor.IronGolemMeleeAttackExecutor;
import org.allaymc.server.entity.ai.executor.SnowGolemCombatExecutor;
import org.allaymc.server.entity.ai.executor.SnowGolemTrailExecutor;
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
import org.allaymc.server.entity.ai.sensor.SkeletonCombatTargetSensor;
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
import org.allaymc.server.entity.component.EntityPhysicsComponentImpl;
import org.allaymc.server.entity.component.FlyingEntityPhysicsComponentImpl;
import org.allaymc.server.entity.component.FoxPouncePhysicsComponentImpl;
import org.allaymc.server.entity.impl.EntityImpl;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
        assertTrue(hasExecutor(golem, IronGolemMeleeAttackExecutor.class));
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
     * Every configured aerial default disables gravity; ordinary land mobs
     * retain gravity.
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
        var aquaticPhysics = ((EntityImpl) aquatic).getComponent(EntityPhysicsComponentImpl.class);
        assertFalse(aquaticPhysics instanceof FlyingEntityPhysicsComponentImpl);
        assertTrue(aquaticPhysics.hasGravity());

        var aerial = EntityTypes.BAT
                .createEntity(EntityInitInfo.builder().dimension(dimension).build());
        assertInstanceOf(EntityIntelligent.class, aerial);
        var aerialGroup = (BehaviorGroupImpl) ((EntityIntelligent) aerial).getBehaviorGroup();
        assertTrue(aerialGroup.getRouteFinder() instanceof SpaceAStarRouteFinder);
        assertTrue(aerialGroup.getControllers().stream().anyMatch(SpatialController.class::isInstance));
        var aerialPhysics = ((EntityImpl) aerial).getComponent(EntityPhysicsComponentImpl.class);
        assertInstanceOf(FlyingEntityPhysicsComponentImpl.class, aerialPhysics);
        assertFalse(aerialPhysics.hasGravity());

        var landMob = createIntelligent(EntityTypes.RABBIT, dimension);
        var landPhysics = ((EntityImpl) landMob).getComponent(EntityPhysicsComponentImpl.class);
        assertFalse(landPhysics instanceof FlyingEntityPhysicsComponentImpl);
        assertTrue(landPhysics.hasGravity());

        for (var type : List.of(
                EntityTypes.ALLAY,
                EntityTypes.BEE,
                EntityTypes.BLAZE,
                EntityTypes.HAPPY_GHAST,
                EntityTypes.PARROT,
                EntityTypes.VEX
        )) {
            var flyer = type.createEntity(EntityInitInfo.builder().dimension(dimension).build());
            assertInstanceOf(EntityIntelligent.class, flyer);
            assertFalse(((EntityImpl) flyer).getComponent(EntityPhysicsComponentImpl.class).hasGravity());
            assertTrue(((BehaviorGroupImpl) ((EntityIntelligent) flyer).getBehaviorGroup()).getRouteFinder()
                    instanceof SpaceAStarRouteFinder);
        }
    }

    /**
     * Creates hostile aerial types and verifies their target movement and
     * three-dimensional route components are registered. The Phantom retains
     * its typed public interface and gravity-free movement contract.
     */
    @Test
    void ghastAndPhantomProfilesUseTargetAwareFlight() {
        var dimension = mock(Dimension.class);

        var ghast = createIntelligent(EntityTypes.GHAST, dimension);
        assertTrue(hasSensor(ghast, NearestCombatPlayerSensor.class));
        assertTrue(hasExecutor(ghast, FollowEntityExecutor.class));

        var phantom = EntityTypes.PHANTOM.createEntity(
                EntityInitInfo.builder().dimension(dimension).build()
        );
        assertInstanceOf(EntityPhantom.class, phantom);
        var intelligentPhantom = assertInstanceOf(EntityIntelligent.class, phantom);
        assertTrue(hasSensor(intelligentPhantom, NearestCombatPlayerSensor.class));
        assertTrue(hasExecutor(intelligentPhantom, MeleeAttackExecutor.class));
        assertTrue(((BehaviorGroupImpl) intelligentPhantom.getBehaviorGroup()).getRouteFinder()
                instanceof SpaceAStarRouteFinder);
        assertFalse(((EntityImpl) phantom).getComponent(EntityPhysicsComponentImpl.class).hasGravity());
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
        assertTrue(hasExecutor(cat, FleeFromEntityExecutor.class));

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
        assertTrue(hasSensor(skeleton, SkeletonCombatTargetSensor.class));
        assertTrue(hasExecutor(skeleton, SkeletonRangedAttackExecutor.class));
        var stray = createIntelligent(EntityTypes.STRAY, dimension);
        assertTrue(hasExecutor(stray, SkeletonRangedAttackExecutor.class));
        var bogged = createIntelligent(EntityTypes.BOGGED, dimension);
        assertTrue(hasExecutor(bogged, SkeletonRangedAttackExecutor.class));
        var witherSkeleton = createIntelligent(EntityTypes.WITHER_SKELETON, dimension);
        assertTrue(hasExecutor(witherSkeleton, SkeletonRangedAttackExecutor.class));

        var snowGolem = createIntelligent(EntityTypes.SNOW_GOLEM, dimension);
        assertTrue(hasCoreExecutor(snowGolem, SnowGolemTrailExecutor.class));
        assertTrue(hasExecutor(snowGolem, SnowGolemCombatExecutor.class));
    }

    /**
     * Creates two registered Fox instances and updates their look controllers independently.
     * Both must expose separate head-yaw and pounce-physics components, turn toward different targets without body
     * pitch, and return their heads to neutral after look targets clear.
     */
    @Test
    void everyFoxInstanceHasIndependentHorizontalHeadLookAndPouncePhysics() {
        var dimension = mock(Dimension.class);
        var first = createIntelligent(EntityTypes.FOX, dimension);
        var second = createIntelligent(EntityTypes.FOX, dimension);

        assertInstanceOf(EntityHeadYawComponent.class, first);
        assertInstanceOf(EntityHeadYawComponent.class, second);
        assertNotSame(first.getBehaviorGroup(), second.getBehaviorGroup());
        var firstHeadYawComponent = ((EntityImpl) first).getComponent(EntityHeadYawComponentImpl.class);
        var secondHeadYawComponent = ((EntityImpl) second).getComponent(EntityHeadYawComponentImpl.class);
        assertNotNull(firstHeadYawComponent);
        assertNotNull(secondHeadYawComponent);
        assertNotSame(firstHeadYawComponent, secondHeadYawComponent);
        var firstPhysics = ((EntityImpl) first).getComponent(FoxPouncePhysicsComponentImpl.class);
        var secondPhysics = ((EntityImpl) second).getComponent(FoxPouncePhysicsComponentImpl.class);
        assertNotNull(firstPhysics);
        assertNotNull(secondPhysics);
        assertNotSame(firstPhysics, secondPhysics);

        first.setLookTarget(new Vector3d(10, 100, 0));
        second.setLookTarget(new Vector3d(-10, -100, 0));
        var firstLook = foxLookController(first);
        var secondLook = foxLookController(second);
        firstLook.control(first);
        secondLook.control(second);

        double firstHeadYaw = ((EntityHeadYawComponent) first).getHeadYaw();
        double secondHeadYaw = ((EntityHeadYawComponent) second).getHeadYaw();
        assertNotEquals(0.0, firstHeadYaw);
        assertNotEquals(0.0, secondHeadYaw);
        assertEquals(0.0, first.getLocation().pitch(), 1.0E-9);
        assertEquals(0.0, second.getLocation().pitch(), 1.0E-9);

        first.setLookTarget(null);
        firstLook.control(first);
        assertEquals(first.getLocation().yaw(), firstHeadYawComponent.getHeadYaw(), 1.0E-9);
        assertEquals(secondHeadYaw, secondHeadYawComponent.getHeadYaw(), 1.0E-9);

        second.setLookTarget(null);
        secondLook.control(second);
        assertEquals(second.getLocation().yaw(), secondHeadYawComponent.getHeadYaw(), 1.0E-9);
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
     * Keeps the shared Fox behavior inactive without a sensor target, then activates it for a dropped food target.
     * This verifies foraging reaches the existing executor through ordinary behavior arbitration.
     */
    @Test
    void foxForagingMemoryActivatesTheHuntingBehavior() {
        var fox = createIntelligent(EntityTypes.FOX, mock(Dimension.class));
        var group = (BehaviorGroupImpl) fox.getBehaviorGroup();
        var huntingBehavior = group.getBehaviors().stream()
                .filter(BehaviorImpl.class::isInstance)
                .map(BehaviorImpl.class::cast)
                .filter(behavior -> behavior.getExecutor() instanceof FoxPounceExecutor)
                .findFirst()
                .orElseThrow();

        assertFalse(huntingBehavior.evaluate(fox));
        fox.getMemoryStorage().put(MemoryTypes.FOX_FOOD_TARGET, 200L);
        assertTrue(huntingBehavior.evaluate(fox));
    }

    /**
     * Creates one intelligent runtime entity from a registered type for inspecting its compiled behavior group.
     */
    private static EntityIntelligent createIntelligent(EntityType<? extends Entity> type, Dimension dimension) {
        return (EntityIntelligent) type.createEntity(EntityInitInfo.builder().dimension(dimension).build());
    }

    /**
     * Returns the registered Fox's configured controller that owns independent head and body orientation.
     */
    private static LookController foxLookController(EntityIntelligent fox) {
        return ((BehaviorGroupImpl) fox.getBehaviorGroup()).getControllers().stream()
                .filter(LookController.class::isInstance)
                .map(LookController.class::cast)
                .findFirst()
                .orElseThrow();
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
