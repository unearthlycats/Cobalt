package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.server.entity.component.animal.TameableAnimalData;

import java.util.Objects;

/**
 * {@code CatTemptationSensor} records the nearest visible player holding cod or salmon for an untamed Cat. Its bounded
 * player scan keeps attraction separate from prey targeting and owner following.
 *
 * <p>
 * The sensor clears temptation for tamed Cats and when no eligible player remains, preventing stale attraction from
 * pulling a pet away from its owner. A changed target is stored in {@code NEAREST_FEEDING_PLAYER} and schedules one
 * sequential metadata broadcast, so the Bedrock tempted flag follows the same observation that starts or stops
 * approach behavior without broadcasting every sensor tick.
 *
 * <p>
 * Candidate selection uses three-dimensional range, current-dimension controlled players, and the shared eye-to-eye
 * visibility check. Equal-distance candidates retain dimension iteration order; the behavior group refreshes the
 * observation periodically, while its follow executor owns route retention between scans.
 */
public class CatTemptationSensor implements Sensor {

    /**
     * Maximum fish-attraction range in blocks.
     */
    private static final double RANGE = 16;
    /**
     * Observation interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;

    /**
     * Selects the nearest fish-holding player and publishes metadata only when attraction state changes.
     * Selection uses the inclusive three-dimensional 16-block range and rejects dead, phantom, non-fish-holding, or
     * occluded candidates before changing memory. Runtime IDs are stored instead of entity references because the
     * follow executor resolves the current player entity from the Cat's dimension on each behavior tick.
     *
     * <p>
     * Untamed Cats follow the selected ID through a separate behavior; this sensor owns only observation memory.
     * Changed memory queues one sequential broadcast so the client flag and movement decision change from the same
     * observation, while unchanged scans avoid repeated metadata packets.
     */
    @Override
    public void sense(EntityIntelligent cat) {
        var memory = cat.getMemoryStorage();
        Long selectedId = null;
        if (!TameableAnimalData.isTamed(cat)) {
            double rangeSquared = RANGE * RANGE;
            double nearestDistanceSquared = rangeSquared;
            EntityPlayer nearest = null;
            for (var player : cat.getDimension().getPlayers()) {
                var candidate = player.getControlledEntity();
                if (candidate == null || candidate.isDead() || candidate.isPhantom()) {
                    continue;
                }
                var heldItem = candidate.getItemInHand();
                if (heldItem == null
                        || heldItem.getCount() <= 0
                        || heldItem.getItemType() != ItemTypes.COD
                        && heldItem.getItemType() != ItemTypes.SALMON) {
                    continue;
                }
                double distanceSquared = cat.getLocation().distanceSquared(candidate.getLocation());
                if (distanceSquared >= nearestDistanceSquared
                        || !EntityPerception.hasLineOfSight(cat, candidate)) {
                    continue;
                }
                nearestDistanceSquared = distanceSquared;
                nearest = candidate;
            }
            if (nearest != null) {
                selectedId = nearest.getRuntimeId();
            }
        }

        Long previousId = memory.get(MemoryTypes.NEAREST_FEEDING_PLAYER);
        if (!Objects.equals(previousId, selectedId)) {
            memory.put(MemoryTypes.NEAREST_FEEDING_PLAYER, selectedId);
            cat.getBehaviorGroup().addSyncedAction(cat::broadcastState);
        }
    }

    /**
     * Returns the configured interval between Cat temptation scans.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
