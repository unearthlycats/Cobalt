package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.joml.Vector3d;

import java.util.SplittableRandom;

/**
 * {@code BatRestExecutor} manages actual Bat resting state rather than
 * adding another random-flight destination. It keeps a Bat motionless beneath
 * a valid ceiling, wakes it for nearby players, and restores ordinary spatial
 * roaming after an awake rest interval.
 */
public class BatRestExecutor implements BehaviorExecutor {

    /**
     * Player distance squared that wakes a resting Bat.
     */
    private static final double WAKE_DISTANCE_SQUARED = 16;
    /**
     * Random awake duration before a Bat may seek a ceiling rest.
     */
    private final int restInterval;
    /**
     * Per-entity random state.
     */
    private SplittableRandom random;
    /**
     * Remaining awake ticks before resting eligibility is checked.
     */
    private int restTimer;

    /**
     * Creates a Bat resting executor with bounded randomized awake intervals.
     *
     * @param restInterval maximum scheduled awake interval in ticks
     * @throws IllegalArgumentException if the interval is nonpositive
     */
    public BatRestExecutor(int restInterval) {
        if (restInterval <= 0) {
            throw new IllegalArgumentException("Bat rest interval must be positive");
        }
        this.restInterval = restInterval;
    }

    /**
     * Initializes per-entity resting state and schedules a randomized first
     * awake interval so nearby Bats do not sleep in unison.
     *
     * @param bat Bat beginning the resting behavior
     */
    @Override
    public void onStart(EntityIntelligent bat) {
        random = new SplittableRandom(bat.getRuntimeId());
        restTimer = random.nextInt(restInterval / 2, restInterval + 1);
        bat.getMemoryStorage().put(MemoryTypes.BAT_RESTING, false);
    }

    /**
     * Wakes for a nearby survival/adventure or creative player, clears spatial
     * motion and routes, then returns to ordinary flight after the rest ends.
     * A resting Bat does not sample a new destination or issue route updates.
     *
     * @param bat Bat updating resting state
     * @return true while the resting behavior remains active
     */
    @Override
    public boolean execute(EntityIntelligent bat) {
        var memory = bat.getMemoryStorage();
        boolean resting = memory.get(MemoryTypes.BAT_RESTING);
        var nearestId = memory.get(MemoryTypes.NEAREST_PLAYER);
        if (nearestId != null) {
            var nearest = bat.getDimension().getEntityManager().getEntity(nearestId);
            if (nearest instanceof EntityPlayer player
                    && !player.isDead()
                    && player.getDimension() == bat.getDimension()
                    && bat.getLocation().distanceSquared(player.getLocation()) <= WAKE_DISTANCE_SQUARED) {
                if (resting) {
                    setResting(bat, false);
                }
                restTimer = random.nextInt(restInterval / 2, restInterval + 1);
                clearRouteAndMotion(bat);
                return true;
            }
        }

        if (resting) {
            clearRouteAndMotion(bat);
            return true;
        }

        if (restTimer > 0) {
            restTimer--;
            return true;
        }
        if (hasSolidCeiling(bat)) {
            setResting(bat, true);
            clearRouteAndMotion(bat);
            restTimer = random.nextInt(restInterval / 2, restInterval + 1);
        } else {
            restTimer = random.nextInt(20, restInterval / 2 + 1);
        }
        return true;
    }

    /**
     * Releases route and motion state when higher-priority work interrupts the
     * Bat rest behavior.
     *
     * @param bat Bat leaving the rest behavior
     */
    @Override
    public void onInterrupt(EntityIntelligent bat) {
        clearRouteAndMotion(bat);
    }

    /**
     * Clears random and resting state when the behavior lifecycle ends.
     *
     * @param bat Bat stopping the rest behavior
     */
    @Override
    public void onStop(EntityIntelligent bat) {
        clearRouteAndMotion(bat);
        random = null;
    }

    /**
     * Returns whether the block immediately above the Bat has collision,
     * excluding one-cell air and missing-world states.
     */
    private static boolean hasSolidCeiling(EntityIntelligent bat) {
        var location = bat.getLocation();
        var above = bat.getDimension().getBlockState(
                (int) Math.floor(location.x()),
                (int) Math.floor(location.y()) + 1,
                (int) Math.floor(location.z())
        );
        return above != null && above.getBlockStateData().hasCollision();
    }

    /**
     * Updates resting memory and broadcasts only when the state changed.
     */
    private static void setResting(EntityIntelligent bat, boolean resting) {
        if (bat.getMemoryStorage().get(MemoryTypes.BAT_RESTING) != resting) {
            bat.getMemoryStorage().put(MemoryTypes.BAT_RESTING, resting);
            bat.broadcastState();
        }
    }

    /**
     * Stops flight, removes the route, and removes only its look ownership.
     */
    private static void clearRouteAndMotion(EntityIntelligent bat) {
        EntityControlHelper.removeRouteTarget(bat);
        bat.setMotion(new Vector3d());
    }
}
