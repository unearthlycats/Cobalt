package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;

/**
 * {@code NearestVillagerSensor} selects the nearest visible Villager for Zombie-family pursuit and keeps that
 * environmental target distinct from nearest-player observation and damage retaliation. It publishes only a runtime
 * ID, leaving entity resolution, route ownership, attack timing, and stale-target cleanup to the behavior executor.
 *
 * <p>
 * Zombie targeting includes both registered Villager generations because their public interfaces and component
 * compositions differ while their Bedrock role is the same. Candidates must be alive, in the same dimension, within
 * the configured three-dimensional range, and visible through {@link EntityPerception}; a failed scan explicitly
 * clears the prior memory so a dead, converted, or departed Villager cannot remain a pursuit target.
 *
 * <p>
 * The sensor scans the dimension entity manager at its configured interval, comparing squared distances to avoid a
 * square root for each candidate. Equal-distance entities preserve the manager's iteration order. The behavior group
 * runs the resulting melee behavior below direct retaliation and alongside ordinary player pursuit, so shelter travel
 * can still preempt combat and target selection does not write into the damage-owned attack memory.
 */
public class NearestVillagerSensor implements Sensor {

    /**
     * Maximum Zombie-to-Villager sensing distance in blocks.
     */
    private final double range;
    /**
     * Behavior-group ticks between Villager scans.
     */
    private final int period;

    /**
     * Creates a Villager sensor retaining its distance and scan interval.
     *
     * @param range maximum three-dimensional sensing distance in blocks
     * @param period behavior-group ticks between scans
     */
    public NearestVillagerSensor(double range, int period) {
        this.range = range;
        this.period = period;
    }

    /**
     * Stores the nearest visible Villager runtime ID or clears the memory when none qualifies. The sensor does not
     * replace damage-retaliation memory, so the Zombie's higher-priority melee behavior can continue defending itself.
     *
     * @param zombie entity whose nearest Villager observation is refreshed
     */
    @Override
    public void sense(EntityIntelligent zombie) {
        EntityLiving nearest = null;
        double nearestDistanceSquared = range * range;
        for (var candidate : zombie.getDimension().getEntityManager().getEntities().values()) {
            if (!(candidate instanceof EntityLiving living)
                    || candidate == zombie
                    || candidate.isDead()
                    || candidate.getDimension() != zombie.getDimension()
                    || !isVillager(candidate.getEntityType())) {
                continue;
            }

            double distanceSquared = zombie.getLocation().distanceSquared(candidate.getLocation());
            if (distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(zombie, candidate)) {
                continue;
            }
            nearest = living;
            nearestDistanceSquared = distanceSquared;
        }

        zombie.getMemoryStorage().put(
                MemoryTypes.NEAREST_VILLAGER,
                nearest == null ? null : nearest.getRuntimeId()
        );
    }

    /**
     * Returns whether the registered entity type is one of Allay's two Villager implementations.
     */
    private static boolean isVillager(org.allaymc.api.entity.type.EntityType<?> type) {
        return type == EntityTypes.VILLAGER || type == EntityTypes.VILLAGER_V2;
    }

    /**
     * Returns the configured interval between Villager scans.
     */
    @Override
    public int getPeriod() {
        return period;
    }
}
