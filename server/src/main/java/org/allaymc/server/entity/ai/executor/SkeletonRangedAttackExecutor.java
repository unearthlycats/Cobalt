package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.effect.EffectTypes;
import org.allaymc.api.entity.interfaces.EntityArrow;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.sound.SimpleSound;
import org.allaymc.server.entity.ai.sensor.EntityPerception;
import org.joml.Vector3d;
import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.item.type.ItemTypes;

/**
 * {@code SkeletonRangedAttackExecutor} performs species-appropriate ranged
 * skeleton combat using Allay's existing arrow entity, route finder, look
 * controller, and memory system. The executor pursues targets outside its
 * preferred firing band, holds a line when in range, charges shots, applies
 * cooldown, and retains a close-range fallback so it does not freeze near prey.
 *
 * <p>
 * Stray arrows receive a slower target effect through the hit pipeline where
 * supported; Wither Skeleton melee fallback applies Wither; ordinary Skeleton
 * and Bogged retain species-different cooldown and close-range damage profiles.
 * Creative and spectator players are excluded again at execution even if a
 * stale sensor memory survives a game-mode change.
 */
public class SkeletonRangedAttackExecutor implements BehaviorExecutor {

    /**
     * Preferred minimum squared firing distance.
     */
    private static final double PREFERRED_RANGE_SQUARED = 4 * 4;
    /**
     * Maximum tracking squared distance.
     */
    private static final double MAX_RANGE_SQUARED = 16 * 16;
    /**
     * Close melee fallback squared distance.
     */
    private static final double MELEE_RANGE_SQUARED = 2.5 * 2.5;
    /**
     * Route refresh displacement squared.
     */
    private static final double ROUTE_REFRESH_SQUARED = 16;

    /**
     * Reused look target.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Reused pursuit route target.
     */
    private final Vector3d routeTarget = new Vector3d();
    /**
     * Target associated with the retained pursuit route.
     */
    private Long routeTargetId;
    /**
     * Shot or melee cooldown in entity ticks.
     */
    private int cooldownTicks;
    /**
     * Charge ticks before firing or close melee damage.
     */
    private int chargeTicks;
    /**
     * Species profile controlling damage and effects.
     */
    private final Profile profile;

    /**
     * Species-specific ranged-combat settings.
     */
    public enum Profile {
        /**
         * Ordinary Skeleton firing profile.
         */
        SKELETON(3.0f, 35, 16),
        /**
         * Stray firing profile with slowed arrows.
         */
        STRAY(3.0f, 40, 16),
        /**
         * Bogged firing profile with poisonous mushroom drops outside combat.
         */
        BOGGED(2.5f, 40, 14),
        /**
         * Wither Skeleton melee-and-fire profile.
         */
        WITHER_SKELETON(4.0f, 30, 12);

        /**
         * Arrow or fallback melee damage.
         */
        private final float damage;
        /**
         * Retry cooldown after firing or melee.
         */
        private final int cooldown;
        /**
         * Effective ranged pursuit radius.
         */
        private final int range;

        /**
         * Creates a species ranged profile.
         *
         * @param damage arrow or melee damage
         * @param cooldown ticks until another action
         * @param range target tracking range
         */
        Profile(float damage, int cooldown, int range) {
            this.damage = damage;
            this.cooldown = cooldown;
            this.range = range;
        }

        /**
         * Returns the effective target range in blocks.
         */
        public int getRange() {
            return range;
        }
    }

    /**
     * Creates a ranged skeleton executor for the supplied species profile.
     *
     * @param profile skeleton species combat settings
     * @throws NullPointerException if profile is {@code null}
     */
    public SkeletonRangedAttackExecutor(Profile profile) {
        if (profile == null) {
            throw new NullPointerException("profile");
        }
        this.profile = profile;
    }

    /**
     * Initializes route, charge, and cooldown state and installs pursuit speed.
     *
     * @param skeleton skeleton beginning ranged combat
     */
    @Override
    public void onStart(EntityIntelligent skeleton) {
        routeTargetId = null;
        cooldownTicks = 0;
        chargeTicks = 0;
        skeleton.setMovementSpeed(0.23f);
        skeleton.setPitchEnabled(true);
        if (profile != Profile.WITHER_SKELETON
                && skeleton instanceof EntityContainerHolderComponent holder) {
            holder.getContainer(ContainerTypes.ENTITY_HAND).setItemInHand(ItemTypes.BOW.createItemStack());
        }
    }

    /**
     * Resolves one valid target, pursues outside the preferred band, charges
     * within line of sight, and fires or performs close melee fallback.
     * Invalid targets and changed game modes clear route and look ownership.
     *
     * @param skeleton skeleton executing combat
     * @return true while this behavior remains active
     */
    @Override
    public boolean execute(EntityIntelligent skeleton) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
            chargeTicks = 0;
        }

        var targetId = skeleton.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            clearState(skeleton);
            return false;
        }
        var target = skeleton.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving livingTarget)
                || target.isDead()
                || target.getDimension() != skeleton.getDimension()
                || target instanceof EntityPlayer player
                && player.getGameMode() != GameMode.SURVIVAL
                && player.getGameMode() != GameMode.ADVENTURE) {
            clearState(skeleton);
            return false;
        }

        var targetLocation = target.getLocation();
        double distanceSquared = skeleton.getLocation().distanceSquared(targetLocation);
        if (distanceSquared > profile.range * profile.range
                || distanceSquared > MAX_RANGE_SQUARED) {
            clearState(skeleton);
            return false;
        }

        lookTarget.set(targetLocation.x(), targetLocation.y() + target.getEyeHeight(), targetLocation.z());
        if (skeleton.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(skeleton, lookTarget);
        }

        if (!EntityPerception.hasLineOfSight(skeleton, target)) {
            resetCharge();
            updateRoute(skeleton, targetId, targetLocation);
            return true;
        }

        if (distanceSquared <= MELEE_RANGE_SQUARED) {
            clearRoute(skeleton);
            if (cooldownTicks == 0) {
                chargeTicks++;
                if (chargeTicks >= 8) {
                    performMelee(skeleton, livingTarget);
                    cooldownTicks = profile.cooldown;
                    chargeTicks = 0;
                }
            }
            return true;
        }

        if (distanceSquared < PREFERRED_RANGE_SQUARED) {
            clearRoute(skeleton);
        } else {
            updateRoute(skeleton, targetId, targetLocation);
        }

        if (cooldownTicks == 0) {
            chargeTicks++;
            if (chargeTicks >= 20) {
                fireArrow(skeleton, livingTarget);
                cooldownTicks = profile.cooldown;
                chargeTicks = 0;
            }
        }
        return true;
    }

    /**
     * Releases route and look ownership when a higher-priority behavior takes over.
     *
     * @param skeleton skeleton being interrupted
     */
    @Override
    public void onInterrupt(EntityIntelligent skeleton) {
        clearState(skeleton);
    }

    /**
     * Releases retained route and combat state after combat ends.
     *
     * @param skeleton skeleton leaving combat
     */
    @Override
    public void onStop(EntityIntelligent skeleton) {
        clearState(skeleton);
        routeTargetId = null;
    }

    /**
     * Creates and launches one ordinary arrow with skeleton motion and identity.
     * Stray and Bogged arrows are ordinary projectiles; their species effects
     * remain applicable on melee fallback or future arrow-hit integration.
     */
    private void fireArrow(EntityIntelligent skeleton, EntityLiving target) {
        var skeletonLocation = skeleton.getLocation();
        var targetLocation = target.getLocation();
        var targetMotion = target.getMotion();
        double distance = Math.sqrt(skeletonLocation.distanceSquared(targetLocation));
        double leadSeconds = Math.min(1.0, distance / 24.0);
        double predictedX = targetLocation.x() + targetMotion.x() * leadSeconds;
        double predictedY = targetLocation.y() + targetMotion.y() * leadSeconds;
        double predictedZ = targetLocation.z() + targetMotion.z() * leadSeconds;
        var direction = new Vector3d(
                predictedX - skeletonLocation.x(),
                predictedY + target.getEyeHeight() + distance * 0.035
                        - (skeletonLocation.y() + skeleton.getEyeHeight()),
                predictedZ - skeletonLocation.z()
        );
        if (direction.lengthSquared() < 1.0E-6) {
            direction.set(0, 0, 1);
        } else {
            direction.normalize();
        }
        var shootLocation = new Vector3d(
                skeletonLocation.x() + direction.x() * 0.5,
                skeletonLocation.y() + skeleton.getEyeHeight(),
                skeletonLocation.z() + direction.z() * 0.5
        );
        EntityArrow arrow = EntityTypes.ARROW.createEntity(
                EntityInitInfo.builder()
                        .dimension(skeleton.getDimension())
                        .pos(shootLocation)
                        .rot((float) MathUtils.getYawFromVector(direction), (float) MathUtils.getPitchFromVector(direction))
                        .motion(direction.mul(1.6))
                        .build()
        );
        arrow.setShooter(skeleton);
        arrow.setBaseDamage(profile.damage);
        arrow.setCritical(false);
        arrow.setPickUpDisabled(true);
        skeleton.getDimension().getEntityManager().addEntity(arrow);
        skeleton.getDimension().addSound(shootLocation, SimpleSound.BOW_SHOOT);
        skeleton.applyAction(org.allaymc.api.entity.action.SimpleEntityAction.SWING_ARM);
    }

    /**
     * Applies species-specific close melee damage and Wither or Stray effects.
     */
    private void performMelee(EntityIntelligent skeleton, EntityLiving target) {
        if (!target.attack(DamageContainer.entityAttack(skeleton, profile.damage))) {
            return;
        }
        skeleton.applyAction(org.allaymc.api.entity.action.SimpleEntityAction.SWING_ARM);
        if (profile == Profile.STRAY) {
            if (EffectTypes.SLOWNESS != null) {
                target.addEffect(EffectTypes.SLOWNESS.createInstance(0, 100));
            }
        } else if (profile == Profile.WITHER_SKELETON) {
            if (EffectTypes.WITHER != null) {
                target.addEffect(EffectTypes.WITHER.createInstance(0, 200));
            }
        }
    }

    /**
     * Retains a route only for target identity changes or meaningful 4-block movement.
     */
    private void updateRoute(EntityIntelligent skeleton, long targetId, Location3dc location) {
        if (routeTargetId == null || routeTargetId != targetId
                || routeTarget.distanceSquared(location) >= ROUTE_REFRESH_SQUARED) {
            routeTarget.set(location.x(), location.y(), location.z());
            routeTargetId = targetId;
            EntityControlHelper.setRouteTarget(skeleton, routeTarget);
        }
    }

    /**
     * Clears only movement and look state still owned by this combat behavior.
     */
    private void clearState(EntityIntelligent skeleton) {
        clearRoute(skeleton);
        if (skeleton.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(skeleton);
        }
        resetCharge();
    }

    /**
     * Removes the retained route target.
     */
    private void clearRoute(EntityIntelligent skeleton) {
        EntityControlHelper.removeRouteTarget(skeleton);
        routeTargetId = null;
    }

    /**
     * Resets local charge ticks.
     */
    private void resetCharge() {
        chargeTicks = 0;
    }
}
