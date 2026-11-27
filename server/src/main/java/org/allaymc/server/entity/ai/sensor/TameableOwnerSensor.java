package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.server.entity.component.animal.TameableAnimalData;

/**
 * {@code TameableOwnerSensor} resolves a tamed Wolf or Cat's persisted owner to an online player in the same dimension.
 * It excludes sitting animals and owners already within three blocks, so owner memory represents a genuine follow need
 * rather than passive proximity.
 *
 * <p>
 * The scan runs every twenty group ticks and reuses the owner's stable UUID from persistent data; the resulting runtime
 * ID is only a temporary navigation target for the current dimension. When the owner is offline, changes dimension, or
 * the animal sits, the sensor explicitly clears the previous target so follow behaviors cannot pursue stale IDs.
 */
public class TameableOwnerSensor implements Sensor {

    /**
     * Squared distance below which following is unnecessary.
     */
    private static final double FOLLOW_DISTANCE_SQUARED = 9;
    /**
     * Owner lookup interval in behavior-group ticks.
     */
    private static final int PERIOD = 20;

    /**
     * Resolves the persisted owner only while it is online, co-located, and far enough away to follow.
     */
    @Override
    public void sense(EntityIntelligent animal) {
        var memory = animal.getMemoryStorage();
        if (!TameableAnimalData.isTamed(animal) || TameableAnimalData.isSitting(animal)) {
            memory.put(MemoryTypes.OWNER_TARGET, null);
            return;
        }
        var owner = TameableAnimalData.findOwner(animal);
        if (owner == null
                || owner.isDead()
                || animal.getLocation().distanceSquared(owner.getLocation()) <= FOLLOW_DISTANCE_SQUARED) {
            memory.put(MemoryTypes.OWNER_TARGET, null);
            return;
        }
        memory.put(MemoryTypes.OWNER_TARGET, owner.getRuntimeId());
    }

    /**
     * Returns the configured owner-resolution interval.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
