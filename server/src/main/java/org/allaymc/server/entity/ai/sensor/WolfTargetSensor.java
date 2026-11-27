package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.interfaces.EntityProjectile;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.player.GameMode;
import org.allaymc.server.entity.component.animal.TameableAnimalData;
import org.joml.primitives.AABBd;

/**
 * {@code WolfTargetSensor} selects nearby skeleton-family prey and briefly retains entities that damaged the Wolf or
 * its owner. Local physics queries bound prey discovery, while recent-damage attribution lets a companion defend its
 * owner without making passive player proximity aggressive.
 *
 * <p>
 * The sensor first preserves a living target during its short engagement window, then checks the Wolf's and online
 * owner's recent damage sources and recent owner-attacked victims before selecting skeleton prey. Projectile sources
 * resolve to their shooter, creative and spectator players are never combat targets, and stale or missing observations
 * explicitly clear {@code ATTACK_TARGET}.
 */
public class WolfTargetSensor implements Sensor {

    /**
     * Skeleton prey and retaliation radius in blocks.
     */
    private static final double RANGE = 12;
    /**
     * Target scan interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;
    /**
     * Recent attacker window in entity ticks.
     */
    private static final long RETALIATION_TICKS = 20;
    /**
     * Selected target retained while it remains valid.
     */
    private Long retainedTargetId;

    /**
     * Retains an unexpired valid target before considering new observations, preventing target oscillation during an
     * engagement. The sensor then prefers a recent attacker of the Wolf or its owner and, when neither exists, a
     * visible entity the owner recently damaged; both retaliation checks use the victim's own tick clock.
     *
     * <p>
     * Skeleton-family prey is the final fallback. Every newly selected candidate must be alive, co-located, in range,
     * and visible; when no candidate qualifies, the sensor clears {@code ATTACK_TARGET} and releases retained identity.
     */
    @Override
    public void sense(EntityIntelligent wolf) {
        if (TameableAnimalData.isSitting(wolf)) {
            retainedTargetId = null;
            wolf.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, null);
            return;
        }
        if (retainedTargetId != null) {
            var retained = wolf.getDimension().getEntityManager().getEntity(retainedTargetId);
            if (isValidCombatTarget(wolf, retained)) {
                wolf.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, retainedTargetId);
                return;
            }
        }

        var owner = TameableAnimalData.findOwner(wolf);
        var attacker = recentAttacker(wolf);
        if (attacker == null && owner != null) {
            attacker = recentAttacker(owner);
        }
        if (isValidCombatTarget(wolf, attacker)) {
            retainTarget(wolf, attacker);
            return;
        }

        var location = wolf.getLocation();
        var bounds = new AABBd(
                location.x() - RANGE, location.y() - RANGE, location.z() - RANGE,
                location.x() + RANGE, location.y() + RANGE, location.z() + RANGE
        );
        EntityLiving ownerAttackTarget = null;
        double nearestOwnerAttackDistanceSquared = RANGE * RANGE;
        EntityLiving nearestSkeleton = null;
        double nearestSkeletonDistanceSquared = RANGE * RANGE;
        for (var candidate : wolf.getDimension().getEntityManager().getPhysicsService()
                .computeCollidingEntities(bounds)) {
            if (!(candidate instanceof EntityLiving living)
                    || !isValidCombatTarget(wolf, candidate)) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            if (!EntityPerception.hasLineOfSight(wolf, candidate)) {
                continue;
            }
            if (owner != null
                    && distanceSquared < nearestOwnerAttackDistanceSquared
                    && wasRecentlyAttackedBy(living, owner)) {
                ownerAttackTarget = living;
                nearestOwnerAttackDistanceSquared = distanceSquared;
            }
            if (isSkeletonPrey(candidate) && distanceSquared < nearestSkeletonDistanceSquared) {
                nearestSkeleton = living;
                nearestSkeletonDistanceSquared = distanceSquared;
            }
        }
        EntityLiving selected = ownerAttackTarget != null ? ownerAttackTarget : nearestSkeleton;
        if (selected == null) {
            retainedTargetId = null;
            wolf.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, null);
            return;
        }
        retainTarget(wolf, selected);
    }

    /**
     * Returns the configured target scan interval.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }

    /**
     * Resolves a recent entity attacker or projectile shooter using the victim's own tick clock.
     */
    private static Entity recentAttacker(EntityLiving victim) {
        var damage = victim.getLastDamage();
        long elapsedTicks = victim.getTick() - victim.getLastDamageTime();
        if (damage == null || elapsedTicks < 0 || elapsedTicks > RETALIATION_TICKS) {
            return null;
        }
        return resolveAttacker(damage.getAttacker());
    }

    /**
     * Returns whether recent damage records the supplied entity or its projectile as the attacker.
     */
    private static boolean wasRecentlyAttackedBy(EntityLiving victim, Entity attacker) {
        var damage = victim.getLastDamage();
        long elapsedTicks = victim.getTick() - victim.getLastDamageTime();
        if (damage == null || elapsedTicks < 0 || elapsedTicks > RETALIATION_TICKS) {
            return false;
        }
        return resolveAttacker(damage.getAttacker()) == attacker;
    }

    /**
     * Resolves projectile damage to its shooter and otherwise preserves direct entity attribution.
     */
    private static Entity resolveAttacker(Object source) {
        if (source instanceof EntityProjectile projectile) {
            return projectile.getShooter();
        }
        return source instanceof Entity entity ? entity : null;
    }

    /**
     * Returns whether a living entity is a valid, non-owner target in the Wolf's dimension and range.
     */
    private static boolean isValidCombatTarget(EntityIntelligent wolf, Entity target) {
        if (!(target instanceof EntityLiving)
                || target == wolf
                || target.isDead()
                || target.getDimension() != wolf.getDimension()
                || wolf.getLocation().distanceSquared(target.getLocation()) > RANGE * RANGE
                || !EntityPerception.hasLineOfSight(wolf, target)) {
            return false;
        }
        if (target instanceof EntityPlayer player) {
            if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) {
                return false;
            }
            var ownerUuid = TameableAnimalData.getOwnerUuid(wolf);
            if (ownerUuid != null && ownerUuid.equals(player.getUniqueId())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Restricts passive prey acquisition to the supported skeleton family.
     */
    private static boolean isSkeletonPrey(Entity entity) {
        var type = entity.getEntityType();
        return type == EntityTypes.SKELETON
                || type == EntityTypes.STRAY
                || type == EntityTypes.BOGGED
                || type == EntityTypes.WITHER_SKELETON;
    }

    /**
     * Retains a target for one bounded engagement window and writes its runtime identity to shared memory.
     */
    private void retainTarget(EntityIntelligent wolf, Entity target) {
        retainedTargetId = target.getRuntimeId();
        wolf.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, retainedTargetId);
    }
}
