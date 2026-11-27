package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;

/**
 * {@code OcelotPlayerAvoidanceSensor} selects the nearest visible player within ten blocks and stores that runtime ID
 * as fear memory. Ocelots react to nearby players without turning ordinary player observation into an attack target.
 *
 * <p>
 * The scan uses the dimension's controlled-player set rather than a world-wide entity query, and rejects absent,
 * dead, phantom, distant, or occluded player entities. It writes {@code FEAR_TARGET} explicitly on every scan, so
 * stale fear ends when the last eligible player leaves range or line of sight.
 *
 * <p>
 * The sensor owns only perception and memory. {@code FleeFromEntityExecutor} derives a stable ground destination
 * from the selected player, while scheduler priority lets that movement replace ambient roaming without affecting
 * other entity types.
 */
public class OcelotPlayerAvoidanceSensor implements Sensor {

    /**
     * Maximum horizontal and vertical player-avoidance range in blocks.
     */
    private static final double RANGE = 10;
    /**
     * Observation interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;

    /**
     * Stores the nearest visible player runtime ID or clears fear memory when no eligible player remains.
     * A separate executor converts the observation into a route without replacing the Ocelot's velocity directly.
     */
    @Override
    public void sense(EntityIntelligent ocelot) {
        var location = ocelot.getLocation();
        double rangeSquared = RANGE * RANGE;
        double nearestDistanceSquared = rangeSquared;
        EntityPlayer nearest = null;
        for (var player : ocelot.getDimension().getPlayers()) {
            var candidate = player.getControlledEntity();
            if (candidate == null
                    || candidate.isDead()
                    || candidate.isPhantom()
                    || candidate.getDimension() != ocelot.getDimension()) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            if (distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(ocelot, candidate)) {
                continue;
            }
            nearestDistanceSquared = distanceSquared;
            nearest = candidate;
        }
        ocelot.getMemoryStorage().put(
                MemoryTypes.FEAR_TARGET,
                nearest == null ? null : nearest.getRuntimeId()
        );
    }

    /**
     * Returns the configured interval between Ocelot player scans.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
