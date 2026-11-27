package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.joml.primitives.AABBd;

/**
 * {@code CreeperCatAvoidanceSensor} observes nearby visible Cats and Ocelots through the local physics index. Creepers
 * avoid these feline threats, while the Cats themselves remain free to roam or follow their owners instead of fleeing
 * from the species they naturally scare away.
 *
 * <p>
 * The bounded query runs every ten group ticks and records only the nearest living feline within six blocks and direct
 * line of sight. When no eligible threat remains, the sensor clears {@code FEAR_TARGET}; the Creeper's escape behavior
 * then releases its route so player pursuit or ambient roaming can resume.
 */
public class CreeperCatAvoidanceSensor implements Sensor {

    /**
     * Cat and Ocelot avoidance radius in blocks.
     */
    private static final double RANGE = 6;
    /**
     * Sensor refresh interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;

    /**
     * Stores the nearest visible Cat or Ocelot ID, or clears stale fear memory when the bounded query has no eligible
     * candidate. The selected ID belongs to the Creeper's separate fear memory, leaving player attack targeting intact.
     */
    @Override
    public void sense(EntityIntelligent creeper) {
        var location = creeper.getLocation();
        var bounds = new AABBd(
                location.x() - RANGE, location.y() - RANGE, location.z() - RANGE,
                location.x() + RANGE, location.y() + RANGE, location.z() + RANGE
        );
        EntityLiving nearest = null;
        double nearestDistanceSquared = RANGE * RANGE;
        for (var candidate : creeper.getDimension().getEntityManager().getPhysicsService()
                .computeCollidingEntities(bounds)) {
            if (!(candidate instanceof EntityLiving living)
                    || candidate.isDead()
                    || candidate.getDimension() != creeper.getDimension()
                    || (candidate.getEntityType() != EntityTypes.CAT
                    && candidate.getEntityType() != EntityTypes.OCELOT)) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            if (distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(creeper, candidate)) {
                continue;
            }
            nearest = living;
            nearestDistanceSquared = distanceSquared;
        }
        creeper.getMemoryStorage().put(
                MemoryTypes.FEAR_TARGET,
                nearest == null ? null : nearest.getRuntimeId()
        );
    }

    /**
     * Returns the configured Creeper observation interval.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
