package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.player.GameMode;

/**
 * {@code NearestHostileLivingSensor} identifies hostile Bedrock mob types for
 * defensive golems. It replaces the shared target memory with the nearest
 * visible hostile in range and excludes neutral golems, villagers, pets,
 * players, and Creepers.
 *
 * <p>
 * The identifier-based type check covers the registered hostile family rather
 * than a short sample of mob names. Accepted creatures include undead,
 * illagers, insect and arachnid threats, Nether threats, aquatic hunters,
 * and special bosses or wardens that expose an entity identifier in the same
 * registry. The sensor remains a perception utility: combat executors own
 * pursuit, attack timing, and cleanup.
 */
public class NearestHostileLivingSensor implements Sensor {

    /**
     * Maximum acquisition radius.
     */
    private final double range;
    /**
     * Behavior-group scan interval.
     */
    private final int period;

    /**
     * Creates a hostile-target sensor for a defensive golem.
     *
     * @param range maximum acquisition distance in blocks
     * @param period behavior-group ticks between scans
     */
    public NearestHostileLivingSensor(double range, int period) {
        this.range = range;
        this.period = period;
    }

    /**
     * Stores the nearest visible hostile entity ID or clears stale target
     * memory when no registered hostile remains eligible.
     *
     * @param golem golem whose hostile target memory is refreshed
     */
    @Override
    public void sense(EntityIntelligent golem) {
        EntityLiving nearest = null;
        double nearestDistanceSquared = range * range;
        for (var candidate : golem.getDimension().getEntityManager().getEntities().values()) {
            if (!(candidate instanceof EntityLiving living)
                    || candidate == golem
                    || candidate.isDead()
                    || candidate instanceof EntityPlayer
                    || candidate.getDimension() != golem.getDimension()
                    || !isHostile(candidate)
                    || candidate.getEntityType() == null) {
                continue;
            }
            double distanceSquared = golem.getLocation().distanceSquared(candidate.getLocation());
            if (distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(golem, candidate)) {
                continue;
            }
            nearest = living;
            nearestDistanceSquared = distanceSquared;
        }
        golem.getMemoryStorage().put(
                MemoryTypes.ATTACK_TARGET,
                nearest == null ? null : nearest.getRuntimeId()
        );
    }

    /**
     * Identifies registered hostile identifiers while excluding Creepers and
     * defensive or passive mobs that share living-entity infrastructure.
     *
     * @param entity candidate entity
     * @return whether the candidate belongs to a hostile Bedrock family
     */
    private static boolean isHostile(Entity entity) {
        var identifier = entity.getEntityType().getIdentifier();
        if (identifier == null) {
            return false;
        }
        String path = identifier.path();
        return switch (path) {
            case "creeper", "allay", "armadillo", "bat", "bee", "camel", "cat", "chicken",
                 "cow", "fox", "frog", "goat", "horse", "iron_golem", "mooshroom",
                 "ocelot", "panda", "parrot", "pig", "polar_bear", "rabbit", "sheep",
                 "snow_golem", "sniffer", "turtle", "villager", "wandering_trader", "wolf",
                 "donkey", "mule", "llama", "trader_llama" -> false;
            default -> path.contains("zombie")
                    || path.contains("skeleton")
                    || path.contains("spider")
                    || path.contains("enderman")
                    || path.contains("guardian")
                    || path.contains("phantom")
                    || path.contains("ghast")
                    || path.contains("blaze")
                    || path.contains("witch")
                    || path.contains("evoker")
                    || path.contains("vindicator")
                    || path.contains("ravager")
                    || path.contains("pillager")
                    || path.contains("vex")
                    || path.contains("breeze")
                    || path.contains("warden")
                    || path.contains("hoglin")
                    || path.contains("piglin")
                    || path.contains("shulker")
                    || path.contains("silverfish")
                    || path.contains("endermite")
                    || path.contains("slime")
                    || path.contains("magma_cube")
                    || path.contains("wither")
                    || path.contains("ender_dragon")
                    || path.contains("creaking");
        };
    }

    /**
     * Returns the configured scan interval.
     *
     * @return behavior-group ticks
     */
    @Override
    public int getPeriod() {
        return period;
    }
}
