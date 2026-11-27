package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.item.data.ItemTags;
import org.allaymc.api.item.type.ItemType;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.server.entity.component.animal.TameableAnimalData;

import java.util.Objects;

/**
 * {@code WolfTemptationSensor} selects visible players holding bones for untamed Wolves or meat for tamed Wolves.
 * The chosen runtime ID drives following behavior and Bedrock temptation metadata without changing combat targeting.
 *
 * <p>
 * Sitting tame Wolves do not acquire a food target, while an eligible target is cleared as soon as its player stops
 * holding the relevant item, leaves range, or becomes occluded. The sensor queues metadata only when the selected ID
 * changes, so periodic observation does not generate redundant state packets.
 */
public class WolfTemptationSensor implements Sensor {

    /**
     * Maximum player attraction range in blocks.
     */
    private static final double RANGE = 16;
    /**
     * Observation interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;

    /**
     * Stores the nearest eligible food-holder or clears stale temptation state.
     */
    @Override
    public void sense(EntityIntelligent wolf) {
        var memory = wolf.getMemoryStorage();
        Long selectedId = null;
        if (memory.get(MemoryTypes.ATTACK_TARGET) == null && !TameableAnimalData.isSitting(wolf)) {
            double rangeSquared = RANGE * RANGE;
            double nearestDistanceSquared = rangeSquared;
            EntityPlayer nearest = null;
            for (var player : wolf.getDimension().getPlayers()) {
                var candidate = player.getControlledEntity();
                if (candidate == null || candidate.isDead() || candidate.isPhantom()) {
                    continue;
                }
                var heldItem = candidate.getItemInHand();
                if (heldItem == null || heldItem.getCount() <= 0 || !isTemptingFood(wolf, heldItem.getItemType())) {
                    continue;
                }
                double distanceSquared = wolf.getLocation().distanceSquared(candidate.getLocation());
                if (distanceSquared >= nearestDistanceSquared
                        || !EntityPerception.hasLineOfSight(wolf, candidate)) {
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
            wolf.getBehaviorGroup().addSyncedAction(wolf::broadcastState);
        }
    }

    /**
     * Returns the configured interval between Wolf temptation scans.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }

    /**
     * Matches taming bones for untamed Wolves and tagged meat for owned Wolves.
     */
    private static boolean isTemptingFood(EntityIntelligent wolf, ItemType<?> itemType) {
        if (TameableAnimalData.isTamed(wolf)) {
            return itemType.hasItemTag(ItemTags.IS_MEAT);
        }
        return itemType == ItemTypes.BONE;
    }
}
