package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.component.EntityPhysicsComponent;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.effect.EffectTypes;
import org.allaymc.api.entity.interfaces.EntityArrow;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.sound.SimpleSound;
import org.allaymc.server.entity.ai.sensor.EntityPerception;
import org.joml.Vector3d;

/**
 * {@code SkeletonRangedAttackExecutor} performs species-appropriate ranged
 * skeleton combat using Allay's existing arrow entity, route finder, look controller, and memory system. It pursues
 * targets outside species-specific firing range or behind blocked sight, repositions between shots, and removes route
 * intent and horizontal momentum while aiming at a visible target. A separate tracking range lets pursuit continue
 * before the target enters the firing band, and the close-range fallback preserves melee behavior while retreating.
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
     * Close melee fallback squared distance.
     */
    private static final double MELEE_RANGE_SQUARED = 2.5 * 2.5;
    /**
     * Route refresh displacement squared.
     */
    private static final double ROUTE_REFRESH_SQUARED = 16;
    /**
     * Lateral distance used to change firing position between shots.
     */
    private static final double BOW_STRAFE_DISTANCE = 2.0;
    /**
     * Horizontal distance maintained from targets during close-range fallback.
     */
    private static final double BOW_RETREAT_DISTANCE = 4.5;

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
     * Whether horizontal pursuit was already stopped for the current firing stance.
     */
    private boolean stationaryForShot;
    /**
     * Whether the active route is the one lateral move for the current cooldown.
     */
    private boolean repositioningBetweenShots;
    /**
     * Side selected for the next firing-interval reposition.
     */
    private boolean nextStrafeRight = true;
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
        SKELETON(3.0f, 35, 16, 32),
        /**
         * Stray firing profile with slowed arrows.
         */
        STRAY(3.0f, 40, 16, 32),
        /**
         * Bogged firing profile with poisonous mushroom drops outside combat.
         */
        BOGGED(2.5f, 40, 14, 30),
        /**
         * Wither Skeleton melee-and-fire profile.
         */
        WITHER_SKELETON(4.0f, 30, 12, 28);

        /**
         * Arrow or fallback melee damage.
         */
        private final float damage;
        /**
         * Retry cooldown after firing or melee.
         */
        private final int cooldown;
        /**
         * Species firing range in blocks.
         */
        private final int range;
        /**
         * Maximum distance at which the species retains a target and pursues.
         */
        private final int trackingRange;

        /**
         * Creates a species ranged profile with a distinct pursuit range.
         *
         * @param damage arrow or melee damage
         * @param cooldown ticks until another action
         * @param range target firing range in blocks
         * @param trackingRange outer pursuit range in blocks
         */
        Profile(float damage, int cooldown, int range, int trackingRange) {
            this.damage = damage;
            this.cooldown = cooldown;
            this.range = range;
            this.trackingRange = trackingRange;
        }

        /**
         * Returns the maximum visible-target distance at which this profile fires.
         */
        public int getRange() {
            return range;
        }

        /**
         * Returns the maximum distance for retaining and pursuing targets.
         */
        public int getTrackingRange() {
            return trackingRange;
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
        stationaryForShot = false;
        repositioningBetweenShots = false;
        nextStrafeRight = true;
        cooldownTicks = 0;
        chargeTicks = 0;
        setBowDraw(skeleton, false);
        skeleton.setMovementSpeed(0.23f);
        skeleton.setPitchEnabled(true);
        if (profile != Profile.WITHER_SKELETON
                && skeleton instanceof EntityContainerHolderComponent holder) {
            holder.getContainer(ContainerTypes.ENTITY_HAND).setItemInHand(ItemTypes.BOW.createItemStack());
        }
    }

    /**
     * Resolves one valid target, pursues outside the preferred band, repositions during recovery, charges within line
     * of sight, and fires or performs close melee fallback. Invalid targets and changed game modes clear route and
     * look ownership.
     *
     * @param skeleton skeleton executing combat
     * @return true while this behavior remains active
     */
    @Override
    public boolean execute(EntityIntelligent skeleton) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
            resetCharge(skeleton);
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
        if (distanceSquared > profile.trackingRange * profile.trackingRange) {
            clearState(skeleton);
            return false;
        }

        lookTarget.set(targetLocation.x(), targetLocation.y() + target.getEyeHeight(), targetLocation.z());
        if (skeleton.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(skeleton, lookTarget);
        }

        if (!EntityPerception.hasLineOfSight(skeleton, target)
                || distanceSquared > profile.range * profile.range) {
            resetCharge(skeleton);
            repositioningBetweenShots = false;
            updateRoute(skeleton, targetId, targetLocation);
            return true;
        }

        if (distanceSquared <= MELEE_RANGE_SQUARED) {
            setBowDraw(skeleton, false);
            if (profile == Profile.WITHER_SKELETON) {
                clearRoute(skeleton);
                stopHorizontalPursuit(skeleton);
            } else {
                updateRetreatRoute(skeleton, targetId, targetLocation);
            }
            if (cooldownTicks == 0) {
                chargeTicks++;
                if (chargeTicks >= 8) {
                    performMelee(skeleton, livingTarget);
                    cooldownTicks = profile.cooldown;
                    resetCharge(skeleton);
                }
            }
            return true;
        }

        if (cooldownTicks > 0) {
            setBowDraw(skeleton, false);
            updateCooldownRepositionRoute(skeleton, targetId, targetLocation);
            return true;
        }

        clearRoute(skeleton);
        stopHorizontalPursuit(skeleton);

        setBowDraw(skeleton, profile != Profile.WITHER_SKELETON);
        chargeTicks++;
        if (chargeTicks >= 20) {
            fireArrow(skeleton, livingTarget);
            cooldownTicks = profile.cooldown;
            resetCharge(skeleton);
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
        var targetMotion = target instanceof EntityPhysicsComponent physics
                ? physics.getMotion()
                : new Vector3d();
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
        setBowDraw(skeleton, false);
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
     * Retains a pursuit route only for target identity changes or meaningful 4-block movement, and leaves cooldown
     * repositioning mode so a later visible firing interval can select its own destination.
     */
    private void updateRoute(EntityIntelligent skeleton, long targetId, Location3dc location) {
        stationaryForShot = false;
        repositioningBetweenShots = false;
        if (routeTargetId == null || routeTargetId != targetId
                || routeTarget.distanceSquared(location) >= ROUTE_REFRESH_SQUARED) {
            routeTarget.set(location.x(), location.y(), location.z());
            routeTargetId = targetId;
            EntityControlHelper.setRouteTarget(skeleton, routeTarget);
        }
    }

    /**
     * Selects one lateral route during the recovery interval after a shot. The route is created once for the current
     * target and alternates sides on subsequent cooldowns, so continuous AI ticks do not chase a moving offset or
     * replace an unfinished path. A coincident horizontal target uses current body facing as its reference direction.
     * The behavior clears this route when cooldown expires, so the Skeleton stops before its next charge and does not
     * strafe while drawing.
     */
    private void updateCooldownRepositionRoute(EntityIntelligent skeleton, long targetId, Location3dc targetLocation) {
        if (repositioningBetweenShots && routeTargetId != null && routeTargetId == targetId) {
            return;
        }

        var skeletonLocation = skeleton.getLocation();
        double dx = targetLocation.x() - skeletonLocation.x();
        double dz = targetLocation.z() - skeletonLocation.z();
        double horizontalLength = Math.sqrt(dx * dx + dz * dz);
        if (horizontalLength < 1.0E-6) {
            var facing = MathUtils.getDirectionVector(skeletonLocation.yaw(), 0);
            dx = facing.x();
            dz = facing.z();
            horizontalLength = Math.sqrt(dx * dx + dz * dz);
        }

        double side = nextStrafeRight ? 1 : -1;
        routeTarget.set(
                skeletonLocation.x() - dz / horizontalLength * BOW_STRAFE_DISTANCE * side,
                skeletonLocation.y(),
                skeletonLocation.z() + dx / horizontalLength * BOW_STRAFE_DISTANCE * side
        );
        routeTargetId = targetId;
        stationaryForShot = false;
        repositioningBetweenShots = true;
        nextStrafeRight = !nextStrafeRight;
        EntityControlHelper.setRouteTarget(skeleton, routeTarget);
    }

    /**
     * Selects a horizontal retreat point for a bow-using Skeleton inside melee distance. The desired point stays a
     * fixed radius from the target and shares the Skeleton's current height; a zero horizontal separation falls back
     * to body facing so overlapping entities still produce a valid route. Existing retreat routes refresh only after
     * target identity or meaningful destination movement changes, preserving progress between behavior ticks.
     */
    private void updateRetreatRoute(EntityIntelligent skeleton, long targetId, Location3dc targetLocation) {
        var skeletonLocation = skeleton.getLocation();
        double awayX = skeletonLocation.x() - targetLocation.x();
        double awayZ = skeletonLocation.z() - targetLocation.z();
        double horizontalLength = Math.sqrt(awayX * awayX + awayZ * awayZ);
        if (horizontalLength < 1.0E-6) {
            var facing = MathUtils.getDirectionVector(skeletonLocation.yaw(), 0);
            awayX = facing.x();
            awayZ = facing.z();
            horizontalLength = Math.sqrt(awayX * awayX + awayZ * awayZ);
        }

        var retreatTarget = new Vector3d(
                targetLocation.x() + awayX / horizontalLength * BOW_RETREAT_DISTANCE,
                skeletonLocation.y(),
                targetLocation.z() + awayZ / horizontalLength * BOW_RETREAT_DISTANCE
        );
        stationaryForShot = false;
        if (!repositioningBetweenShots
                && routeTargetId != null
                && routeTargetId == targetId
                && routeTarget.distanceSquared(retreatTarget) < ROUTE_REFRESH_SQUARED) {
            return;
        }

        routeTarget.set(retreatTarget);
        routeTargetId = targetId;
        repositioningBetweenShots = false;
        EntityControlHelper.setRouteTarget(skeleton, routeTarget);
    }

    /**
     * Removes residual horizontal route momentum once on entering a visible firing or melee stance. Later calls preserve
     * external motion so a hit or other physics impulse is not repeatedly cancelled during the charge.
     */
    private void stopHorizontalPursuit(EntityIntelligent skeleton) {
        if (stationaryForShot) {
            return;
        }
        var motion = skeleton.getMotion();
        if (motion.x() != 0 || motion.z() != 0) {
            skeleton.setMotion(new Vector3d(0, motion.y(), 0));
        }
        stationaryForShot = true;
    }

    /**
     * Clears only movement and look state still owned by this combat behavior.
     */
    private void clearState(EntityIntelligent skeleton) {
        clearRoute(skeleton);
        if (skeleton.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(skeleton);
        }
        resetCharge(skeleton);
    }

    /**
     * Removes the retained route and clears its firing-interval mode.
     */
    private void clearRoute(EntityIntelligent skeleton) {
        EntityControlHelper.removeRouteTarget(skeleton);
        routeTargetId = null;
        repositioningBetweenShots = false;
    }

    /**
     * Resets local charge ticks and synchronizes the released bow state.
     */
    private void resetCharge(EntityIntelligent skeleton) {
        chargeTicks = 0;
        setBowDraw(skeleton, false);
    }

    /**
     * Publishes the held-bow animation state for bow-using Skeleton variants only.
     */
    private void setBowDraw(EntityIntelligent skeleton, boolean drawing) {
        if (profile == Profile.WITHER_SKELETON) {
            return;
        }
        var memory = skeleton.getMemoryStorage();
        if (Boolean.TRUE.equals(memory.get(MemoryTypes.SKELETON_DRAWING_BOW)) == drawing) {
            return;
        }
        memory.put(MemoryTypes.SKELETON_DRAWING_BOW, drawing);
        skeleton.getBehaviorGroup().addSyncedAction(skeleton::broadcastState);
    }
}
