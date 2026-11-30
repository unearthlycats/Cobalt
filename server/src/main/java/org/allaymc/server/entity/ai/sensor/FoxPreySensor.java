package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.component.EntityBabyComponent;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityItem;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.data.ItemTags;
import org.joml.primitives.AABBd;

/**
 * {@code FoxPreySensor} selects nearby living prey and edible dropped items for a Fox. It scans the local physics
 * index and publishes one prey-first decision so hunting and foraging cannot compete for the same movement behavior.
 *
 * <p>
 * Chickens, rabbits, cod, salmon, tropical fish, and baby turtles on land are valid prey; line of sight and a
 * six-block spherical distance bound reject unsuitable candidates. The nearest eligible prey takes precedence
 * over food, preventing an item drop from diverting an active hunt. If no prey is visible, the nearest food-tagged
 * item within eight blocks becomes the foraging target. A scan with neither clears both Fox target memories so the
 * existing hunting behavior releases its controls and ambient roaming can resume.
 */
public class FoxPreySensor implements Sensor {

    /**
     * Maximum prey sensing distance, in blocks.
     */
    private static final double PREY_RANGE = 6;
    /**
     * Squared prey radius shared by sensing and active-target validation.
     */
    private static final double PREY_RANGE_SQUARED = PREY_RANGE * PREY_RANGE;
    /**
     * Maximum food-search distance, in blocks.
     */
    private static final double FOOD_RANGE = 8;
    /**
     * Sensor refresh interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;

    /**
     * Selects the nearest valid prey before considering edible dropped items, then replaces stale Fox target memories.
     *
     * <p>
     * The broad physics-index query is bounded by the prey radius, while squared distance limits prey to a sphere.
     * Food uses a shorter range and does not require line of sight because the existing route finder can approach
     * items around obstacles. The two memories are mutually exclusive: combat always wins, and an empty scan clears
     * both so an old entity ID cannot keep the behavior active.
     */
    @Override
    public void sense(EntityIntelligent fox) {
        var location = fox.getLocation();
        var bounds = new AABBd(
                location.x() - PREY_RANGE, location.y() - PREY_RANGE, location.z() - PREY_RANGE,
                location.x() + PREY_RANGE, location.y() + PREY_RANGE, location.z() + PREY_RANGE
        );
        EntityLiving nearest = null;
        double nearestDistanceSquared = PREY_RANGE_SQUARED;
        EntityItem nearestFood = null;
        double nearestFoodDistanceSquared = FOOD_RANGE * FOOD_RANGE;
        for (var candidate : fox.getDimension().getEntityManager().getPhysicsService()
                .computeCollidingEntities(bounds)) {
            if (candidate.isDead() || candidate.getDimension() != fox.getDimension()) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            if (candidate instanceof EntityLiving living
                    && isPrey(candidate)
                    && distanceSquared < nearestDistanceSquared
                    && EntityPerception.hasLineOfSight(fox, candidate)) {
                nearestDistanceSquared = distanceSquared;
                nearest = living;
            } else if (candidate instanceof EntityItem item
                    && isFood(item)
                    && distanceSquared < nearestFoodDistanceSquared) {
                nearestFoodDistanceSquared = distanceSquared;
                nearestFood = item;
            }
        }
        var memory = fox.getMemoryStorage();
        memory.put(MemoryTypes.ATTACK_TARGET, nearest == null ? null : nearest.getRuntimeId());
        memory.put(
                MemoryTypes.FOX_FOOD_TARGET,
                nearest == null && nearestFood != null ? nearestFood.getRuntimeId() : null
        );
    }

    /**
     * Returns whether a candidate remains strictly inside the sensor's six-block spherical prey radius.
     * {@code FoxPounceExecutor} uses the same boundary between scans so stale memory cannot extend pursuit.
     */
    public static boolean isWithinPreyRange(EntityIntelligent fox, org.allaymc.api.entity.Entity candidate) {
        return fox.getLocation().distanceSquared(candidate.getLocation()) < PREY_RANGE_SQUARED;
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
     * Returns whether a dropped item has a positive stack count and the food tag.
     */
    private static boolean isFood(EntityItem item) {
        var stack = item.getItemStack();
        return stack != null
                && stack.getCount() > 0
                && stack.getItemType().hasItemTag(ItemTags.IS_FOOD);
    }

    /**
     * Returns the behavior-group tick interval between prey and food scans.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
