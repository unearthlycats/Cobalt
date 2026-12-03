package org.allaymc.server.entity.type;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.entity.type.EntityType;
import org.allaymc.api.entity.interfaces.EntityBogged;
import org.allaymc.api.entity.interfaces.EntitySkeleton;
import org.allaymc.api.entity.interfaces.EntityStray;
import org.allaymc.api.entity.interfaces.EntityWitherSkeleton;
import org.allaymc.server.entity.ai.behavior.BehaviorImpl;
import org.allaymc.server.entity.ai.behaviorgroup.BehaviorGroupImpl;
import org.allaymc.server.entity.ai.controller.FluctuateController;
import org.allaymc.server.entity.ai.controller.LookController;
import org.allaymc.server.entity.ai.controller.WalkController;
import org.allaymc.server.entity.ai.executor.FlatRandomRoamExecutor;
import org.allaymc.server.entity.ai.executor.SkeletonRangedAttackExecutor;
import org.allaymc.server.entity.ai.route.finder.FlatAStarRouteFinder;
import org.allaymc.server.entity.ai.route.posevaluator.WalkingPosEvaluator;
import org.allaymc.server.entity.ai.sensor.SkeletonCombatTargetSensor;
import org.allaymc.server.entity.component.EntityAIComponentImpl;
import org.allaymc.server.entity.component.EntityHeadYawComponentImpl;
import org.allaymc.server.entity.component.EntityLivingComponentImpl;
import org.allaymc.server.entity.component.EntityParallelTickComponentImpl;
import org.allaymc.server.entity.component.EntityPhysicsComponentImpl;
import org.allaymc.server.entity.component.EntityUndeadComponentImpl;
import org.allaymc.server.entity.component.humanlike.EntityHumanLikeBaseComponentImpl;
import org.allaymc.server.entity.component.humanlike.EntityHumanLikeContainerHolderComponentImpl;
import org.allaymc.server.entity.data.EntityId;
import org.allaymc.server.entity.impl.EntityBoggedIntelligentImpl;
import org.allaymc.server.entity.impl.EntitySkeletonIntelligentImpl;
import org.allaymc.server.entity.impl.EntityStrayIntelligentImpl;
import org.allaymc.server.entity.impl.EntityWitherSkeletonIntelligentImpl;

import java.util.Objects;

/**
 * {@code SkeletonFamilyTypeFactory} creates typed Skeleton, Stray, Bogged, and Wither Skeleton entities with living,
 * undead, physics, AI, head yaw, ranged targeting, and species-specific combat components.
 *
 * <p>
 * The factory preserves each generated public skeleton interface by selecting a handwritten intelligent implementation
 * instead of replacing a typed implementation with {@code EntityIntelligentMobImpl}. Each profile receives fresh
 * component state and a fresh behavior group, while the shared ranged executor separates each species' firing distance
 * from its longer pursuit limit. The shared {@code WalkController} and {@code LookController} give movement and
 * orientation one route-driven pipeline: body yaw follows movement while a route exists, then turns toward a stationary
 * combat target when aiming. Head yaw stays within the configured offset of the body, so large target turns move the
 * body rather than twisting the neck.
 *
 * <p>
 * Visible targets in range stop route movement without cancelling vertical physics; targets beyond the firing band
 * remain pursuable through the same route finder. Cooldown movement uses that controller pipeline, then the route is
 * cleared before the next charge so the Skeleton settles and faces its target while drawing.
 */
public final class SkeletonFamilyTypeFactory {

    /**
     * Bounds target-facing Skeleton head yaw so the body turns for larger combat-direction changes.
     */
    private static final int SKELETON_MAX_HEAD_YAW_OFFSET_DEGREES = 75;

    /**
     * Prevents construction of this stateless typed factory.
     */
    private SkeletonFamilyTypeFactory() {
    }

    /**
     * Casts an implementation-specific entity type to its public typed API.
     * The Allay builder returns the implementation type, while callers require
     * the corresponding interface for typed entity creation.
     *
     * @param type implementation-specific entity type
     * @param <T> public entity interface
     * @param <I> implementation entity type
     * @return typed public entity type view
     */
    @SuppressWarnings("unchecked")
    private static <T extends Entity> EntityType<T> cast(EntityType<? extends Entity> type) {
        return (EntityType<T>) (EntityType<?>) type;
    }

    /**
     * Creates the four typed skeleton family entity types.
     *
     * @return fresh entity types registered by the Allay builder
     */
    public static SkeletonTypes createTypes() {
        var skeleton = create(
                EntitySkeletonIntelligentImpl.class,
                EntityId.SKELETON,
                20,
                true,
                SkeletonRangedAttackExecutor.Profile.SKELETON
        );
        var stray = create(
                EntityStrayIntelligentImpl.class,
                EntityId.STRAY,
                20,
                true,
                SkeletonRangedAttackExecutor.Profile.STRAY
        );
        var bogged = create(
                EntityBoggedIntelligentImpl.class,
                EntityId.BOGGED,
                16,
                true,
                SkeletonRangedAttackExecutor.Profile.BOGGED
        );
        var wither = create(
                EntityWitherSkeletonIntelligentImpl.class,
                EntityId.WITHER_SKELETON,
                20,
                false,
                SkeletonRangedAttackExecutor.Profile.WITHER_SKELETON
        );
        return new SkeletonTypes(
                cast(skeleton),
                cast(stray),
                cast(bogged),
                cast(wither)
        );
    }

    /**
     * Creates one typed skeleton family entity type.
     *
     * @param implementation handwritten intelligent implementation class
     * @param entityId vanilla entity identifier
     * @param maxHealth initial maximum health
     * @param sunlightIgnition whether sunlight starts combustion
     * @param profile species ranged profile
     * @return configured typed entity type
     */
    private static <T extends Entity> EntityType<T> create(
            Class<? extends T> implementation,
            EntityId entityId,
            float maxHealth,
            boolean sunlightIgnition,
            SkeletonRangedAttackExecutor.Profile profile
    ) {
        Objects.requireNonNull(implementation, "implementation");
        Objects.requireNonNull(entityId, "entityId");
        Objects.requireNonNull(profile, "profile");
        return AllayEntityType.builder(implementation)
                .vanillaEntity(entityId)
                .addComponent(EntityHumanLikeBaseComponentImpl::new, EntityHumanLikeBaseComponentImpl.class)
                .addComponent(() -> {
                    var containerHolder = new EntityHumanLikeContainerHolderComponentImpl();
                    if (profile != SkeletonRangedAttackExecutor.Profile.WITHER_SKELETON) {
                        containerHolder.getContainer(ContainerTypes.ENTITY_HAND)
                                .setItemInHand(ItemTypes.BOW.createItemStack());
                    }
                    return containerHolder;
                }, EntityHumanLikeContainerHolderComponentImpl.class)
                .addComponent(() -> {
                    var component = new EntityLivingComponentImpl();
                    component.setMaxHealth(maxHealth);
                    return component;
                }, EntityLivingComponentImpl.class)
                .addComponent(() -> new EntityUndeadComponentImpl() {
                    /**
                     * Returns the species sunlight rule supplied by the factory.
                     */
                    @Override
                    public boolean ignitedBySunlight() {
                        return sunlightIgnition;
                    }
                }, EntityUndeadComponentImpl.class)
                .addComponent(EntityPhysicsComponentImpl::new, EntityPhysicsComponentImpl.class)
                .addComponent(EntityHeadYawComponentImpl::new, EntityHeadYawComponentImpl.class)
                .addComponent(EntityParallelTickComponentImpl::new, EntityParallelTickComponentImpl.class)
                .addComponent(() -> new EntityAIComponentImpl(createBehaviorGroup(profile)),
                        EntityAIComponentImpl.class)
                .build();
    }

    /**
     * Creates a skeleton behavior group with combat priority over roaming,
     * species-specific ranged execution, and shared movement and orientation
     * controllers. Route direction owns body yaw during movement; a target owns
     * it while stopped, and the head remains within its configured yaw offset.
     *
     * @param profile ranged and melee tuning
     * @return fresh behavior group
     */
    private static BehaviorGroupImpl createBehaviorGroup(SkeletonRangedAttackExecutor.Profile profile) {
        return BehaviorGroupImpl.builder()
                .sensor(new SkeletonCombatTargetSensor(profile.getTrackingRange(), 10))
                .behavior(BehaviorImpl.builder()
                        .executor(new SkeletonRangedAttackExecutor(profile))
                        .evaluator(entity -> entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null)
                        .priority(3)
                        .controls(BehaviorControl.MOVE, BehaviorControl.LOOK, BehaviorControl.TARGET)
                        .build())
                .behavior(BehaviorImpl.builder()
                        .executor(new FlatRandomRoamExecutor(
                                0.10f, 9, 100, false, -1, true, 10
                        ))
                        .evaluator(entity -> true)
                        .priority(1)
                        .controls(BehaviorControl.MOVE)
                        .build())
                .controller(new WalkController(0.02, 20))
                .controller(new LookController(
                        true,
                        true,
                        20,
                        SKELETON_MAX_HEAD_YAW_OFFSET_DEGREES,
                        true
                ))
                .controller(new FluctuateController())
                .routeFinder(new FlatAStarRouteFinder(new WalkingPosEvaluator()))
                .build();
    }

    /**
     * Created typed skeleton-family entity types.
     *
     * @param skeleton Skeleton type
     * @param stray Stray type
     * @param bogged Bogged type
     * @param witherSkeleton Wither Skeleton type
     */
    public record SkeletonTypes(
            EntityType<EntitySkeleton> skeleton,
            EntityType<EntityStray> stray,
            EntityType<EntityBogged> bogged,
            EntityType<EntityWitherSkeleton> witherSkeleton
    ) {
    }
}
