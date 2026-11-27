package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.component.EntityBabyComponent;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.joml.primitives.AABBd;

/**
 * {@code FoxPreySensor} selects Bedrock fox prey through the dimension's local physics index: chickens, rabbits, cod,
 * salmon, tropical fish, and baby turtles outside water. The restricted prey set keeps fox hunting separate from
 * player awareness and prevents a generic melee target scan from making foxes attack unrelated entities.
 *
 * <p>
 * The sensor performs one bounded spatial query every ten behavior-group ticks, then rejects dead, distant, or
 * occluded candidates before choosing the nearest valid runtime ID. A scan with no prey clears {@code ATTACK_TARGET},
 * allowing the pounce executor to release its route and resume the fox's ambient roaming behavior.
 */
public class FoxPreySensor implements Sensor {

    /**
     * Horizontal and vertical prey sensing radius in blocks.
     */
    private static final double RANGE = 12;
    /**
     * Sensor refresh interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;

    /**
     * Finds the nearest visible supported prey in the local spatial region and replaces stale prey memory.
     */
    @Override
    public void sense(EntityIntelligent fox) {
        var location = fox.getLocation();
        var bounds = new AABBd(
                location.x() - RANGE, location.y() - RANGE, location.z() - RANGE,
                location.x() + RANGE, location.y() + RANGE, location.z() + RANGE
        );
        EntityLiving nearest = null;
        double nearestDistanceSquared = RANGE * RANGE;
        for (var candidate : fox.getDimension().getEntityManager().getPhysicsService()
                .computeCollidingEntities(bounds)) {
            if (!(candidate instanceof EntityLiving living)
                    || candidate.isDead()
                    || candidate.getDimension() != fox.getDimension()
                    || !isPrey(candidate)) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            if (distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(fox, candidate)) {
                continue;
            }
            nearestDistanceSquared = distanceSquared;
            nearest = living;
        }
        fox.getMemoryStorage().put(
                MemoryTypes.ATTACK_TARGET,
                nearest == null ? null : nearest.getRuntimeId()
        );
    }

    /**
     * Returns whether a candidate belongs to the fox's supported prey set.
     */
    private static boolean isPrey(org.allaymc.api.entity.Entity candidate) {
        var type = candidate.getEntityType();
        if (type == EntityTypes.CHICKEN
                || type == EntityTypes.RABBIT
                || type == EntityTypes.COD
                || type == EntityTypes.SALMON
                || type == EntityTypes.TROPICALFISH) {
            return true;
        }
        return type == EntityTypes.TURTLE
                && candidate instanceof EntityBabyComponent babyComponent
                && babyComponent.isBaby()
                && !candidate.isTouchingWater();
    }

    /**
     * Returns the interval between local prey scans.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
