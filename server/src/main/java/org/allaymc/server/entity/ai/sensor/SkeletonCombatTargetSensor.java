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

/**
 * {@code SkeletonCombatTargetSensor} selects players and justified defensive
 * targets for a ranged skeleton. The sensor refreshes shared attack memory
 * periodically, retains direct and projectile retaliation only while the
 * attacker is alive and eligible, and excludes allies and invalid game modes.
 *
 * <p>
 * Player targets use survival or adventure mode. Living non-player targets are
 * limited to defensive targets that recently damaged the skeleton and to
 * creatures the skeleton can naturally engage, such as Wolves and Iron or
 * Snow Golems. Every accepted candidate must be in range, in the same
 * dimension, alive, and visible through the shared line-of-sight check.
 */
public class SkeletonCombatTargetSensor implements Sensor {

    /**
     * Maximum target acquisition radius in blocks.
     */
    private final double range;
    /**
     * Behavior-group ticks between target scans.
     */
    private final int period;
    /**
     * Recent retaliation window in entity ticks.
     */
    private static final long RETALIATION_TICKS = 100;

    /**
     * Creates a skeleton combat sensor with the supplied range and period.
     *
     * @param range maximum acquisition distance in blocks
     * @param period behavior-group ticks between scans
     */
    public SkeletonCombatTargetSensor(double range, int period) {
        this.range = range;
        this.period = period;
    }

    /**
     * Replaces the shared attack target with one valid nearby player or
     * defensive target, or clears stale attack memory when nothing qualifies.
     *
     * @param skeleton skeleton whose target memory is refreshed
     */
    @Override
    public void sense(EntityIntelligent skeleton) {
        EntityLiving nearestPlayer = null;
        EntityLiving nearestDefensiveTarget = null;
        double nearestPlayerDistanceSquared = range * range;
        double nearestDefensiveDistanceSquared = range * range;
        var recentAttacker = recentAttacker(skeleton);

        for (var candidate : skeleton.getDimension().getEntityManager().getEntities().values()) {
            if (!(candidate instanceof EntityLiving living)
                    || candidate == skeleton
                    || candidate.isDead()
                    || candidate.getDimension() != skeleton.getDimension()
                    || living.getEntityType() == EntityTypes.SKELETON
                    || living.getEntityType() == EntityTypes.STRAY
                    || living.getEntityType() == EntityTypes.BOGGED
                    || living.getEntityType() == EntityTypes.WITHER_SKELETON) {
                continue;
            }

            double distanceSquared = skeleton.getLocation().distanceSquared(candidate.getLocation());
            if (distanceSquared > range * range
                    || !EntityPerception.hasLineOfSight(skeleton, candidate)) {
                continue;
            }

            if (candidate instanceof EntityPlayer player) {
                var gameMode = player.getGameMode();
                if ((gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE)
                        && distanceSquared < nearestPlayerDistanceSquared) {
                    nearestPlayer = player;
                    nearestPlayerDistanceSquared = distanceSquared;
                }
            } else if (candidate == recentAttacker
                    || candidate.getEntityType() == EntityTypes.WOLF
                    || candidate.getEntityType() == EntityTypes.IRON_GOLEM
                    || candidate.getEntityType() == EntityTypes.SNOW_GOLEM) {
                if (distanceSquared < nearestDefensiveDistanceSquared) {
                    nearestDefensiveTarget = living;
                    nearestDefensiveDistanceSquared = distanceSquared;
                }
            }
        }

        EntityLiving selected = nearestDefensiveTarget != null ? nearestDefensiveTarget : nearestPlayer;
        skeleton.getMemoryStorage().put(
                MemoryTypes.ATTACK_TARGET,
                selected == null ? null : selected.getRuntimeId()
        );
    }

    /**
     * Resolves direct and projectile damage attribution inside the
     * retaliation window while leaving stale damage unapplied.
     *
     * @param skeleton skeleton whose recent damage is inspected
     * @return recent attacker entity or {@code null}
     */
    private static Entity recentAttacker(EntityLiving skeleton) {
        var damage = skeleton.getLastDamage();
        long elapsedTicks = skeleton.getTick() - skeleton.getLastDamageTime();
        if (damage == null || elapsedTicks < 0 || elapsedTicks > RETALIATION_TICKS) {
            return null;
        }
        var source = damage.getAttacker();
        if (source instanceof EntityProjectile projectile) {
            return projectile.getShooter();
        }
        return source instanceof Entity entity ? entity : null;
    }

    /**
     * Returns the configured interval between target scans.
     *
     * @return behavior-group ticks
     */
    @Override
    public int getPeriod() {
        return period;
    }
}
