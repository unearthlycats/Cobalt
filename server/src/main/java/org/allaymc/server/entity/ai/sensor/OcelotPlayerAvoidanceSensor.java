package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.item.type.ItemTypes;

/**
 * {@code OcelotPlayerAvoidanceSensor} separates fish-player approach
 * memory from close-player fear memory for cautious Ocelots. Sneaking fish
 * holders may attract an Ocelot within bounded range, while nearby moving
 * players drive the same executor-owned flee behavior used for ordinary fear.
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
        double feedingDistanceSquared = rangeSquared;
        EntityPlayer nearest = null;
        EntityPlayer feeding = null;
        for (var player : ocelot.getDimension().getPlayers()) {
            var candidate = player.getControlledEntity();
            if (candidate == null
                    || candidate.isDead()
                    || candidate.isPhantom()
                    || candidate.getDimension() != ocelot.getDimension()) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            var heldItem = candidate.getItemInHand();
            boolean holdingFish = heldItem != null
                    && heldItem.getCount() > 0
                    && (heldItem.getItemType() == ItemTypes.COD
                    || heldItem.getItemType() == ItemTypes.SALMON);
            if (holdingFish && candidate.isSneaking()) {
                if (distanceSquared >= 4 && distanceSquared < feedingDistanceSquared
                        && EntityPerception.hasLineOfSight(ocelot, candidate)) {
                    feeding = candidate;
                    feedingDistanceSquared = distanceSquared;
                }
                continue;
            }
            if (distanceSquared < 36 && !candidate.isSneaking()
                    && EntityPerception.hasLineOfSight(ocelot, candidate)) {
                if (distanceSquared < nearestDistanceSquared) {
                    nearestDistanceSquared = distanceSquared;
                    nearest = candidate;
                }
            }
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
        ocelot.getMemoryStorage().put(
                MemoryTypes.NEAREST_FEEDING_PLAYER,
                feeding == null ? null : feeding.getRuntimeId()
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
