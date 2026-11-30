package org.allaymc.server.entity.type;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityPhantom;
import org.allaymc.api.entity.type.EntityType;
import org.allaymc.server.entity.ai.behavior.BehaviorImpl;
import org.allaymc.server.entity.ai.behaviorgroup.BehaviorGroupImpl;
import org.allaymc.server.entity.ai.controller.FluctuateController;
import org.allaymc.server.entity.ai.controller.LookController;
import org.allaymc.server.entity.ai.controller.SpatialController;
import org.allaymc.server.entity.ai.controller.WalkController;
import org.allaymc.server.entity.ai.executor.BatRestExecutor;
import org.allaymc.server.entity.ai.executor.CreeperFuseExecutor;
import org.allaymc.server.entity.ai.executor.FleeFromEntityExecutor;
import org.allaymc.server.entity.ai.executor.EndermanAngerMetadataExecutor;
import org.allaymc.server.entity.ai.executor.EndermanDamageTeleportExecutor;
import org.allaymc.server.entity.ai.executor.FlatRandomRoamExecutor;
import org.allaymc.server.entity.ai.executor.FollowEntityExecutor;
import org.allaymc.server.entity.ai.executor.FoxPounceExecutor;
import org.allaymc.server.entity.ai.executor.GoatRamExecutor;
import org.allaymc.server.entity.ai.executor.GuardianLaserExecutor;
import org.allaymc.server.entity.ai.executor.IronGolemMeleeAttackExecutor;
import org.allaymc.server.entity.ai.executor.MeleeAttackExecutor;
import org.allaymc.server.entity.ai.executor.PassiveAnimalIdleLookExecutor;
import org.allaymc.server.entity.ai.executor.SpatialRandomRoamExecutor;
import org.allaymc.server.entity.ai.executor.SnowGolemCombatExecutor;
import org.allaymc.server.entity.ai.executor.SnowGolemTrailExecutor;
import org.allaymc.server.entity.ai.executor.TameableOwnerFollowExecutor;
import org.allaymc.server.entity.ai.route.finder.FlatAStarRouteFinder;
import org.allaymc.server.entity.ai.route.finder.SpaceAStarRouteFinder;
import org.allaymc.server.entity.ai.route.posevaluator.AerialPosEvaluator;
import org.allaymc.server.entity.ai.route.posevaluator.AquaticPosEvaluator;
import org.allaymc.server.entity.ai.route.posevaluator.WalkingPosEvaluator;
import org.allaymc.server.entity.ai.sensor.CatTemptationSensor;
import org.allaymc.server.entity.ai.sensor.CreeperCatAvoidanceSensor;
import org.allaymc.server.entity.ai.sensor.EndermanGazeSensor;
import org.allaymc.server.entity.ai.sensor.FoxPreySensor;
import org.allaymc.server.entity.ai.sensor.GoatRamTargetSensor;
import org.allaymc.server.entity.ai.sensor.NearestCombatPlayerSensor;
import org.allaymc.server.entity.ai.sensor.NearestPlayerSensor;
import org.allaymc.server.entity.ai.sensor.OcelotPlayerAvoidanceSensor;
import org.allaymc.server.entity.ai.sensor.TameableOwnerSensor;
import org.allaymc.server.entity.ai.sensor.WolfTargetSensor;
import org.allaymc.server.entity.ai.sensor.WolfTemptationSensor;
import org.allaymc.server.entity.ai.sensor.NearestHostileLivingSensor;
import org.allaymc.server.entity.component.EntityAIComponentImpl;
import org.allaymc.server.entity.component.EntityBabyComponentImpl;
import org.allaymc.server.entity.component.EntityHeadYawComponentImpl;
import org.allaymc.server.entity.component.EntityLivingComponentImpl;
import org.allaymc.server.entity.component.AquaticLivingComponentImpl;
import org.allaymc.server.entity.component.EntityParallelTickComponentImpl;
import org.allaymc.server.entity.component.EntityPhysicsComponentImpl;
import org.allaymc.server.entity.component.FlyingEntityPhysicsComponentImpl;
import org.allaymc.server.entity.component.FoxPouncePhysicsComponentImpl;
import org.allaymc.server.entity.component.animal.TameableAnimalData;
import org.allaymc.server.entity.data.EntityId;
import org.allaymc.server.entity.impl.EntityIntelligentMobImpl;
import org.allaymc.server.entity.impl.EntityPhantomIntelligentImpl;

import java.util.Objects;

/**
 * {@code AmbientLandMobTypeFactory} composes intelligent entity defaults from existing living, physics, AI, and
 * rotation components. It supplies species-tuned ground and spatial roaming, plus dedicated behavior groups for
 * supported mobs whose sensing or actions have been implemented.
 *
 * <p>
 * Default entity references for many land mobs otherwise resolve to a base entity without health, movement, or an AI
 * tick component. This factory installs the complete {@code EntityIntelligent} component set and gives each type its
 * own tuning profile; the behavior group is created by the AI provider for every entity instance, so memories,
 * executors, routes, and random schedules are never shared. The existing walking evaluator remains responsible for
 * terrain validation, while the route finder and controllers retain their ordinary ownership of path following and
 * orientation. Profiles separate movement speed, trip radius, rest frequency, and look schedule. Endermen, Creepers,
 * foxes, goats, Wolves, Cats, Ocelots, and golems add dedicated sensors and
 * higher-priority executors; the other profiles receive ambient roaming and
 * observation only. Cat temptation requires raw fish and uses nearby movement
 * cues for fear, while Iron and Snow Golems keep their melee, projectile, and
 * trail behavior distinct from the shared baseline. This distinction prevents
 * generic movement from implying unsupported combat, work, or species
 * abilities. Water-avoiding destinations keep ground registrations within
 * their navigation domain. Spatial profiles use a full-volume 3D route finder and
 * gravity-free physics only for aerial entities; aquatic entities retain buoyancy and water validation. Bats add
 * ceiling rest, Ghasts maintain distance from targets, Phantoms pursue targets, and Guardians retain distinct ranged
 * attacks. Typed registrations that cannot use {@code EntityIntelligentMobImpl} remain outside the generic entity
 * type, with the Phantom using a typed intelligent implementation for the same spatial components.
 */
public final class AmbientLandMobTypeFactory {

    /**
     * Profiles tune health, speed, wandering radius, pauses, and look schedule for each supported land-mob default.
     */
    public enum Profile {
        /** Slow armadillo movement uses long pauses and quiet head looks. */
        ARMADILLO(12, 0.075f, 6, 140, 18, PassiveAnimalIdleLookExecutor.Profile.SHEEP),
        /** Cats combine short roaming with owner following and Creeper avoidance. */
        CAT(10, 0.11f, 8, 75, 28, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Foxes hunt supported animals and forage dropped food when prey is absent. */
        FOX(10, 0.12f, 9, 80, 30, PassiveAnimalIdleLookExecutor.Profile.CHICKEN),
        /** Mooshrooms use relaxed grazing-animal pacing and long rests. */
        MOOSHROOM(10, 0.09f, 7, 130, 20, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Ocelots make cautious, moderate-length trips between brief observations. */
        OCELOT(10, 0.11f, 7, 100, 26, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Rabbits use the quickest short-range movement profile. */
        RABBIT(3, 0.13f, 6, 55, 32, PassiveAnimalIdleLookExecutor.Profile.CHICKEN),
        /** Sniffers move slowly and pause longer between broad walks. */
        SNIFFER(14, 0.07f, 9, 150, 16, PassiveAnimalIdleLookExecutor.Profile.SHEEP),
        /** Endermen observe gaze, retaliate, and escape damage while retaining passive roaming. */
        ENDERMAN(40, 0.10f, 10, 120, 20, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Goats retain ambient movement and can ram eligible stationary targets. */
        GOAT(10, 0.11f, 8, 85, 24, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Pandas favor slow, short trips and long pauses. */
        PANDA(20, 0.09f, 7, 135, 18, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Piglins use a moderate walking pace and alert-looking schedule. */
        PIGLIN(16, 0.10f, 9, 85, 26, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Polar bears move slowly and pause between compact trips. */
        POLAR_BEAR(30, 0.09f, 7, 140, 18, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Spiders use a quicker ground-walking profile with short rests. */
        SPIDER(16, 0.12f, 8, 85, 28, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Wolves combine ambient roaming with taming, owner following, and defense. */
        WOLF(8, 0.11f, 8, 85, 26, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Camel husks use steady hostile-mob roaming without invented attacks. */
        CAMEL_HUSK(20, 0.10f, 9, 105, 22, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Cave spiders use quicker short trips and frequent glances. */
        CAVE_SPIDER(12, 0.13f, 8, 75, 30, PassiveAnimalIdleLookExecutor.Profile.CHICKEN),
        /** Creepers pursue visible combat players and use a cancellable, metadata-synchronized fuse. */
        CREEPER(20, 0.10f, 7, 115, 18, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Endermites use short, quick trips and frequent observations. */
        ENDERMITE(8, 0.12f, 6, 65, 32, PassiveAnimalIdleLookExecutor.Profile.CHICKEN),
        /** Evokers receive cautious ambient movement without generic melee behavior. */
        EVOKER(24, 0.09f, 7, 130, 18, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Hoglins use a broad range and a steady hostile-mob pace. */
        HOGLIN(40, 0.11f, 10, 100, 28, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Parched use a medium-range hostile roaming profile. */
        PARCHED(20, 0.10f, 8, 105, 24, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Piglin brutes use steady movement and moderately frequent glances. */
        PIGLIN_BRUTE(50, 0.10f, 9, 100, 26, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Pillagers retain measured movement while ranged combat remains unsupported. */
        PILLAGER(24, 0.10f, 8, 115, 22, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Ravagers use slower turns and long rests appropriate to their size. */
        RAVAGER(100, 0.08f, 9, 160, 16, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Silverfish use short, quick trips and the briefest rest profile. */
        SILVERFISH(8, 0.12f, 6, 65, 32, PassiveAnimalIdleLookExecutor.Profile.CHICKEN),
        /** Vindicators use measured hostile roaming with alert glances. */
        VINDICATOR(24, 0.10f, 8, 95, 26, PassiveAnimalIdleLookExecutor.Profile.PIG),
        /** Witches pause often and observe before choosing another short trip. */
        WITCH(26, 0.09f, 7, 135, 18, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Copper golems use slow short-range trips and long rests. */
        COPPER_GOLEM(16, 0.08f, 5, 145, 18, PassiveAnimalIdleLookExecutor.Profile.SHEEP),
        /** Iron golems move slowly and turn their bodies gradually. */
        IRON_GOLEM(100, 0.08f, 7, 165, 14, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Snow golems use brief trips and frequent ambient looks. */
        SNOW_GOLEM(4, 0.10f, 6, 105, 28, PassiveAnimalIdleLookExecutor.Profile.CHICKEN),
        /** Villagers use short, cautious trips and relaxed observation. */
        VILLAGER(20, 0.08f, 6, 145, 16, PassiveAnimalIdleLookExecutor.Profile.COW),
        /** Wandering traders pause longer between slow, modest trips. */
        WANDERING_TRADER(20, 0.08f, 6, 165, 14, PassiveAnimalIdleLookExecutor.Profile.SHEEP);

        private final float maxHealth; // maximum health in damage points
        private final float movementSpeed; // commanded blocks per tick
        private final int roamRange; // configured horizontal trip radius in blocks
        private final int restFrequency; // maximum randomized rest in entity ticks
        private final int bodyTurnDegrees; // maximum route-driven body turn per AI tick
        private final PassiveAnimalIdleLookExecutor.Profile lookProfile; // scheduled ambient attention pattern

        /**
         * Creates one tuning profile with explicit health, movement, rest, turn, and look settings.
         */
        Profile(float maxHealth, float movementSpeed, int roamRange, int restFrequency, int bodyTurnDegrees,
                PassiveAnimalIdleLookExecutor.Profile lookProfile) {
            this.maxHealth = maxHealth;
            this.movementSpeed = movementSpeed;
            this.roamRange = roamRange;
            this.restFrequency = restFrequency;
            this.bodyTurnDegrees = bodyTurnDegrees;
            this.lookProfile = lookProfile;
        }

        /**
         * Returns whether this species restores baby scale from persisted NBT.
         */
        private boolean supportsBabyVariant() {
            return switch (this) {
                case ARMADILLO, CAT, FOX, GOAT, HOGLIN, MOOSHROOM, OCELOT, PANDA,
                     PIGLIN, POLAR_BEAR, RABBIT, SNIFFER, VILLAGER, WOLF -> true;
                default -> false;
            };
        }
    }
    /**
     * {@code SpatialDomain} distinguishes navigation validity for water-borne
     * and open-air entities. The enum selects the spatial position evaluator,
     * while species tuning remains supplied by each factory call.
     */
    public enum SpatialDomain {
        /** Aquatic routing requires water cells and a valid 3D route. */
        AQUATIC,
        /** Aerial routing permits open non-colliding cells and avoids lava. */
        AERIAL
    }

    /**
     * {@code SpatialProfile} selects species-specific combat composition for
     * 3D entity registrations. PASSIVE keeps generic roaming, while GUARDIAN
     * and ELDER_GUARDIAN add ranged aquatic laser behavior. BAT rests, GHAST
     * keeps distance from targets, and PHANTOM pursues targets in three
     * dimensions.
     */
    public enum SpatialProfile {
        /** Generic 3D roaming without a species-specific combat profile. */
        PASSIVE,
        /** Guardian aquatic targeting and charged laser damage behavior. */
        GUARDIAN,
        /** Elder Guardian targeting with a stronger charged laser profile. */
        ELDER_GUARDIAN,
        /** Bat ceiling-rest and nearby-player wake behavior. */
        BAT,
        /** Ghast target following maintains a distant aerial combat position. */
        GHAST,
        /** Phantom target pursuit uses the 3D route and melee behavior. */
        PHANTOM
    }

    /**
     * Creates a default entity type with fresh living, movement, rotation, and AI components.
     * The supplied profile controls the entity's configured health, wandering pace, idle schedule, and body-turn bound;
     * Foxes additionally receive pounce-aware landing physics and horizontal-only look control. Baby-capable profiles
     * retain baby scale from NBT before spawn. Mutable components and behavior groups are constructed separately for
     * every entity created by the returned type.
     *
     * @throws NullPointerException if {@code entityId} or {@code profile} is {@code null}
     */
    public static EntityType<Entity> create(EntityId entityId, Profile profile) {
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(profile, "profile");
        var builder = AllayEntityType.builder(EntityIntelligentMobImpl.class)
                .vanillaEntity(entityId);
        if (profile.supportsBabyVariant()) {
            builder.addComponent(EntityBabyComponentImpl::new, EntityBabyComponentImpl.class);
        }
        return builder
                .addComponent(
                        () -> new EntityLivingComponentImpl(profile.maxHealth, profile.maxHealth),
                        EntityLivingComponentImpl.class
                )
                .addComponent(() -> {
                    EntityPhysicsComponentImpl physics = profile == Profile.FOX
                            ? new FoxPouncePhysicsComponentImpl()
                            : new EntityPhysicsComponentImpl();
                    if (profile == Profile.IRON_GOLEM) {
                        physics.setKnockbackResistance(1.0f);
                    }
                    return physics;
                }, EntityPhysicsComponentImpl.class)
                .addComponent(EntityHeadYawComponentImpl::new, EntityHeadYawComponentImpl.class)
                .addComponent(EntityParallelTickComponentImpl::new, EntityParallelTickComponentImpl.class)
                .addComponent(() -> new EntityAIComponentImpl(createBehaviorGroup(profile)), EntityAIComponentImpl.class)
                .build();
    }

    /**
     * Creates a spatial intelligent entity type with fresh living, physics,
     * head-yaw, tick, and AI components. Aquatic and aerial profiles use the
     * same 3D route finder and controller, but the domain evaluator prevents
     * water mobs from leaving water and flying mobs from entering collision or
     * lava cells.
     *
     * @param entityId vanilla identifier for the spatial entity type
     * @param domain movement domain selecting aquatic or aerial validation
     * @param maxHealth initial maximum health in damage points
     * @param speed walking-equivalent spatial movement speed
     * @param range horizontal trip radius
     * @param verticalRange maximum vertical variation
     * @param restRange upper bound for randomized resting intervals
     * @throws NullPointerException if {@code entityId} or {@code domain} is {@code null}
     */
    public static EntityType<Entity> createSpatial(
            EntityId entityId,
            SpatialDomain domain,
            float maxHealth,
            float speed,
            double range,
            double verticalRange,
            int restRange
    ) {
        return createSpatial(
                entityId,
                domain,
                SpatialProfile.PASSIVE,
                maxHealth,
                speed,
                range,
                verticalRange,
                restRange
        );
    }

    /**
     * Creates a spatial intelligent entity type with an optional species
     * behavior profile. Guardian types add their laser, while Ghasts and
     * Phantoms select target movement appropriate to their aerial combat role.
     * All profiles retain the same 3D physics and route framework.
     *
     * @param entityId vanilla identifier
     * @param domain aquatic or aerial navigation evaluator
     * @param profile species-specific spatial behavior profile
     * @param maxHealth initial maximum health
     * @param speed spatial movement speed
     * @param range horizontal trip radius
     * @param verticalRange vertical trip variation
     * @param restRange upper rest interval
     */
    public static EntityType<Entity> createSpatial(
            EntityId entityId,
            SpatialDomain domain,
            SpatialProfile profile,
            float maxHealth,
            float speed,
            double range,
            double verticalRange,
            int restRange
    ) {
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(profile, "profile");
        if (!Float.isFinite(maxHealth) || maxHealth <= 0
                || !Float.isFinite(speed) || speed <= 0
                || !Double.isFinite(range) || range <= 0
                || !Double.isFinite(verticalRange) || verticalRange < 0
                || restRange <= 0) {
            throw new IllegalArgumentException("Spatial entity profile values must be valid");
        }
        return AllayEntityType.builder(EntityIntelligentMobImpl.class)
                .vanillaEntity(entityId)
                .addComponent(
                        () -> domain == SpatialDomain.AQUATIC
                                ? new AquaticLivingComponentImpl(maxHealth)
                                : new EntityLivingComponentImpl(maxHealth, maxHealth),
                        EntityLivingComponentImpl.class
                )
                .addComponent(() -> domain == SpatialDomain.AERIAL
                                ? new FlyingEntityPhysicsComponentImpl()
                                : new EntityPhysicsComponentImpl(),
                        EntityPhysicsComponentImpl.class)
                .addComponent(EntityHeadYawComponentImpl::new, EntityHeadYawComponentImpl.class)
                .addComponent(EntityParallelTickComponentImpl::new, EntityParallelTickComponentImpl.class)
                .addComponent(() -> new EntityAIComponentImpl(
                        createSpatialBehaviorGroup(domain, profile, speed, range, verticalRange, restRange)
                ), EntityAIComponentImpl.class)
                .build();
    }

    /**
     * Creates the typed Phantom with gravity-free movement and its aerial
     * pursuit behavior. The concrete implementation also satisfies the
     * intelligent contract required by the shared 3D route and controller
     * systems without changing the public Phantom interface.
     *
     * @return a fresh component-backed Phantom type
     */
    public static EntityType<EntityPhantom> createPhantom() {
        return AllayEntityType.builder(EntityPhantomIntelligentImpl.class)
                .vanillaEntity(EntityId.PHANTOM)
                .addComponent(() -> new EntityLivingComponentImpl(20, 20), EntityLivingComponentImpl.class)
                .addComponent(FlyingEntityPhysicsComponentImpl::new, EntityPhysicsComponentImpl.class)
                .addComponent(EntityHeadYawComponentImpl::new, EntityHeadYawComponentImpl.class)
                .addComponent(EntityParallelTickComponentImpl::new, EntityParallelTickComponentImpl.class)
                .addComponent(() -> new EntityAIComponentImpl(createSpatialBehaviorGroup(
                        SpatialDomain.AERIAL, SpatialProfile.PHANTOM, 0.13f, 18, 8, 140
                )), EntityAIComponentImpl.class)
                .build();
    }

    /**
     * Creates one spatial behavior group with passive observation, 3D roaming,
     * bounded movement, and the selected cell evaluator. Target profiles add
     * their own sensing and movement, while the roaming behavior remains the
     * lower-priority fallback when no species target is available.
     *
     * @param domain aquatic or aerial route validation domain
     * @param speed spatial movement speed
     * @param range horizontal trip radius
     * @param verticalRange maximum vertical variation
     * @param restRange upper bound for randomized rest
     * @return fresh behavior state for exactly one entity
     */
    private static BehaviorGroupImpl createSpatialBehaviorGroup(
            SpatialDomain domain,
            SpatialProfile profile,
            float speed,
            double range,
            double verticalRange,
            int restRange
    ) {
        var builder = BehaviorGroupImpl.builder()
                .sensor(new NearestPlayerSensor(8, 0, 20))
                .coreBehavior(BehaviorImpl.builder()
                        .executor(new PassiveAnimalIdleLookExecutor(
                                domain == SpatialDomain.AQUATIC
                                        ? PassiveAnimalIdleLookExecutor.Profile.CHICKEN
                                        : PassiveAnimalIdleLookExecutor.Profile.PIG
                        ))
                        .evaluator(entity -> true)
                        .controls(BehaviorControl.LOOK)
                        .build())
                .behavior(BehaviorImpl.builder()
                        .executor(new SpatialRandomRoamExecutor(speed, range, verticalRange, restRange))
                        .evaluator(entity -> true)
                        .priority(1)
                        .controls(BehaviorControl.MOVE)
                        .build());
        if (profile == SpatialProfile.GUARDIAN || profile == SpatialProfile.ELDER_GUARDIAN) {
            double attackRange = profile == SpatialProfile.ELDER_GUARDIAN ? 16 : 14;
            float damage = profile == SpatialProfile.ELDER_GUARDIAN ? 8 : 6;
            builder.sensor(new NearestCombatPlayerSensor(attackRange, 10))
                    .behavior(BehaviorImpl.builder()
                            .executor(new GuardianLaserExecutor(attackRange, damage))
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        } else if (profile == SpatialProfile.BAT) {
            builder.sensor(new NearestPlayerSensor(4, 0, 10))
                    .behavior(BehaviorImpl.builder()
                            .executor(new BatRestExecutor(150))
                            .controls()
                            .evaluator(entity -> true)
                            .priority(1)
                            .build());
        } else if (profile == SpatialProfile.GHAST) {
            builder.sensor(new NearestCombatPlayerSensor(32, 10))
                    .behavior(BehaviorImpl.builder()
                            .executor(new FollowEntityExecutor(
                                    MemoryTypes.ATTACK_TARGET,
                                    speed,
                                    32 * 32,
                                    14 * 14
                            ))
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        } else if (profile == SpatialProfile.PHANTOM) {
            builder.sensor(new NearestCombatPlayerSensor(32, 10))
                    .behavior(BehaviorImpl.builder()
                            .executor(new MeleeAttackExecutor(
                                    MemoryTypes.ATTACK_TARGET, speed, 32, true, 20, 3.5, false
                            ))
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        }
        if (domain == SpatialDomain.AQUATIC) {
            builder.routeFinder(new SpaceAStarRouteFinder(new AquaticPosEvaluator()));
        } else {
            builder.routeFinder(new SpaceAStarRouteFinder(new AerialPosEvaluator()));
        }
        return builder
                .controller(new SpatialController(0.025, speed * 2))
                .controller(new LookController(true, true, 18))
                .controller(new FluctuateController())
                .build();
    }

    /**
     * Creates a behavior group using the profile's route, look, and species-specific registrations.
     * The nearest-player sensor refreshes passive observations every twenty group ticks, while dedicated sensors add
     * only the target memories required by the selected profile. Fox prey and food memories activate one shared
     * behavior, so combat takes precedence over foraging without a second movement owner. Fox idle glances remain
     * horizontal, and its look controller never converts target elevation into body pitch; independent head yaw still
     * follows targets. Special behaviors outrank ambient roaming; the route evaluator continues to reject unsupported
     * ground positions, and the existing controllers alone apply motion and orientation. Endermen publish anger metadata through a control-free core
     * behavior; untamed Cats approach visible cod- or salmon-holding players and synchronize temptation state only
     * when that target changes. Each
     * entity receives its own group and state, preventing scheduler, random, route, or memory sharing between mobs.
     */
    private static BehaviorGroupImpl createBehaviorGroup(Profile profile) {
        var builder = BehaviorGroupImpl.builder()
                .sensor(new NearestPlayerSensor(8, 0, 20))
                .coreBehavior(BehaviorImpl.builder()
                        .executor(new PassiveAnimalIdleLookExecutor(profile.lookProfile, profile == Profile.FOX))
                        .evaluator(entity -> true)
                        .controls(BehaviorControl.LOOK)
                        .build())
                .behavior(BehaviorImpl.builder()
                        .executor(new FlatRandomRoamExecutor(
                                profile.movementSpeed, profile.roamRange, profile.restFrequency,
                                false, -1, true, 10
                        ))
                        .evaluator(entity -> profile != Profile.WOLF
                                && profile != Profile.CAT
                                || !TameableAnimalData.isSitting(entity))
                        .priority(1)
                        .controls(BehaviorControl.MOVE)
                        .build());
        if (profile == Profile.ENDERMAN) {
            builder.sensor(new EndermanGazeSensor())
                    .coreBehavior(BehaviorImpl.builder()
                            .executor(new EndermanAngerMetadataExecutor())
                            .evaluator(entity -> true)
                            .controls()
                            .build())
                    .coreBehavior(BehaviorImpl.builder()
                            .executor(new EndermanDamageTeleportExecutor())
                            .controls()
                            .evaluator(entity -> true)
                            .build())
                    .behavior(BehaviorImpl.builder()
                            .executor(new MeleeAttackExecutor(MemoryTypes.ATTACK_TARGET, 0.30f, 64, true, 20))
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(2)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        } else if (profile == Profile.CREEPER) {
            builder.sensor(new CreeperCatAvoidanceSensor())
                    .sensor(new NearestCombatPlayerSensor(16, 10))
                    .behavior(BehaviorImpl.builder()
                            .executor(new FleeFromEntityExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.FEAR_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                            .build())
                    .behavior(BehaviorImpl.builder()
                            .executor(new CreeperFuseExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(2)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        } else if (profile == Profile.FOX) {
            builder.sensor(new FoxPreySensor())
                    .behavior(BehaviorImpl.builder()
                            .executor(new FoxPounceExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null
                                    || entity.getMemoryStorage().get(MemoryTypes.FOX_FOOD_TARGET) != null)
                            .priority(2)
                            .controls(
                                    BehaviorControl.MOVE, BehaviorControl.LOOK,
                                    BehaviorControl.TARGET, BehaviorControl.JUMP
                            )
                            .build());
        } else if (profile == Profile.GOAT) {
            builder.sensor(new GoatRamTargetSensor())
                    .behavior(BehaviorImpl.builder()
                            .executor(new GoatRamExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(2)
                            .controls(
                                    BehaviorControl.MOVE, BehaviorControl.LOOK,
                                    BehaviorControl.TARGET, BehaviorControl.JUMP
                            )
                            .build());
        } else if (profile == Profile.WOLF || profile == Profile.CAT) {
            builder.sensor(new TameableOwnerSensor())
                    .behavior(BehaviorImpl.builder()
                            .executor(new TameableOwnerFollowExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.OWNER_TARGET) != null)
                            .priority(2)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                            .build());
            if (profile == Profile.WOLF) {
                builder.sensor(new WolfTargetSensor())
                        .sensor(new WolfTemptationSensor())
                        .behavior(BehaviorImpl.builder()
                                .executor(new MeleeAttackExecutor(MemoryTypes.ATTACK_TARGET, 0.32f, 12, true, 18))
                                .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                                .priority(3)
                                .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                                .build())
                        .behavior(BehaviorImpl.builder()
                                .executor(new FollowEntityExecutor(
                                        MemoryTypes.NEAREST_FEEDING_PLAYER,
                                        0.16f,
                                        256,
                                        2.25
                                ))
                                .evaluator(entity -> entity.getMemoryStorage()
                                        .get(MemoryTypes.ATTACK_TARGET) == null
                                        && entity.getMemoryStorage().get(MemoryTypes.NEAREST_FEEDING_PLAYER) != null)
                                .priority(3)
                                .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                                .build());
            }
        }
        if (profile == Profile.CAT) {
            builder.sensor(new CatTemptationSensor())
                    .behavior(BehaviorImpl.builder()
                            .executor(new FleeFromEntityExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.FEAR_TARGET) != null)
                            .priority(4)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                            .build())
                    .behavior(BehaviorImpl.builder()
                            .executor(new FollowEntityExecutor(
                                    MemoryTypes.NEAREST_FEEDING_PLAYER,
                                    0.06f,
                                    256,
                                    2.25
                            ))
                            .evaluator(entity -> entity.getMemoryStorage()
                                    .get(MemoryTypes.NEAREST_FEEDING_PLAYER) != null
                                    && entity.getMemoryStorage().get(MemoryTypes.FEAR_TARGET) == null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                            .build());
        }
        if (profile == Profile.OCELOT) {
            builder.sensor(new OcelotPlayerAvoidanceSensor())
                    .behavior(BehaviorImpl.builder()
                            .executor(new FleeFromEntityExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.FEAR_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                            .build())
                    .behavior(BehaviorImpl.builder()
                            .executor(new FollowEntityExecutor(
                                    MemoryTypes.NEAREST_FEEDING_PLAYER,
                                    0.12f,
                                    256,
                                    2.25
                            ))
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.FEAR_TARGET) == null
                                    && entity.getMemoryStorage().get(MemoryTypes.NEAREST_FEEDING_PLAYER) != null)
                            .priority(2)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                            .build());
        }
        if (profile == Profile.IRON_GOLEM) {
            builder.sensor(new NearestHostileLivingSensor(24, 10))
                    .behavior(BehaviorImpl.builder()
                            .executor(new IronGolemMeleeAttackExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        }
        if (profile == Profile.SNOW_GOLEM) {
            builder.sensor(new NearestHostileLivingSensor(16, 10))
                    .coreBehavior(BehaviorImpl.builder()
                            .executor(new SnowGolemTrailExecutor())
                            .evaluator(entity -> true)
                            .controls()
                            .build())
                    .behavior(BehaviorImpl.builder()
                            .executor(new SnowGolemCombatExecutor())
                            .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                            .priority(3)
                            .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                            .build());
        }
        return builder
                .controller(new WalkController(0.025, profile.bodyTurnDegrees))
                .controller(new LookController(
                        true, true, profile.bodyTurnDegrees, profile != Profile.FOX
                ))
                .controller(new FluctuateController())
                .routeFinder(new FlatAStarRouteFinder(new WalkingPosEvaluator()))
                .build();
    }

    /**
     * Prevents callers from constructing a factory instance that owns no state.
     */
    private AmbientLandMobTypeFactory() {
    }
}
