package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3d;

import java.util.SplittableRandom;

/**
 * {@code SpatialRandomRoamExecutor} maintains one bounded 3D destination for
 * aquatic or flying entities. It varies trip radius and vertical range, inserts
 * randomized rests, and leaves spatial path validity to the configured route
 * finder and position evaluator. The shared bat-rest memory suspends destination
 * updates while the separate resting behavior owns flight state.
 */
public class SpatialRandomRoamExecutor implements BehaviorExecutor {

    /**
     * Horizontal trip radius in blocks.
     */
    private final double range;
    /**
     * Maximum vertical variation in one trip.
     */
    private final double verticalRange;
    /**
     * Upper bound for randomized rest duration.
     */
    private final int restRange;
    /**
     * Speed installed while roaming.
     */
    private final float speed;
    /**
     * Per-entity random stream.
     */
    private SplittableRandom random;
    /**
     * Remaining idle ticks before the next destination.
     */
    private int idleTicks;
    /**
     * Destination retained between executor ticks.
     */
    private Vector3d target;
    /**
     * Bounded stuck counter for abandoning unreachable routes.
     */
    private int stuckTicks;
    /**
     * Whether a route segment was observed after the latest destination.
     */
    private boolean hadMoveDirection;
    /**
     * Distance at the previous progress check.
     */
    private double bestDistanceSquared = Double.MAX_VALUE;

    /**
     * Creates a spatial roaming behavior with independent speed and range tuning.
     *
     * @param speed movement speed installed for this behavior
     * @param range maximum horizontal destination radius
     * @param verticalRange maximum vertical destination variation
     * @param restRange maximum randomized rest in entity ticks
     */
    public SpatialRandomRoamExecutor(float speed, double range, double verticalRange, int restRange) {
        if (!Double.isFinite(range) || range <= 0
                || !Double.isFinite(verticalRange) || verticalRange < 0
                || !Double.isFinite(speed) || speed <= 0
                || restRange <= 0) {
            throw new IllegalArgumentException("Spatial roaming values must be positive and finite");
        }
        this.speed = speed;
        this.range = range;
        this.verticalRange = verticalRange;
        this.restRange = restRange;
    }

    /**
     * Initializes per-entity scheduling and chooses a short randomized first rest
     * instead of synchronizing all spatial mobs on the same destination tick.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        random = new SplittableRandom(entity.getRuntimeId());
        idleTicks = random.nextInt(5, Math.max(6, restRange / 3));
        target = null;
        stuckTicks = 0;
        hadMoveDirection = false;
        bestDistanceSquared = Double.MAX_VALUE;
        entity.setMovementSpeed(speed);
        entity.setPitchEnabled(true);
    }

    /**
     * Retains a 3D destination until it is reached or lost, schedules a randomized
     * rest after completion, and samples a bounded replacement without arbitrarily
     * changing motion or recalculating a route every tick.
     *
     * <p>
     * While {@code BAT_RESTING} is true, the executor releases its retained route
     * and returns without choosing another destination. The Bat rest executor owns
     * awake timing and sleep transitions; this check prevents the always-active
     * roaming behavior from restoring movement intent after the Bat settles.
     *
     * @param entity spatial entity being controlled
     * @return true while roaming remains active
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        if (Boolean.TRUE.equals(entity.getMemoryStorage().get(MemoryTypes.BAT_RESTING))) {
            if (target != null) {
                clearTarget(entity);
            }
            return true;
        }

        if (target != null) {
            double distanceSquared = entity.getLocation().distanceSquared(target);
            if (entity.hasMoveDirection()) {
                hadMoveDirection = true;
            }
            if (distanceSquared < 1.0
                    || hadMoveDirection && !entity.hasMoveDirection()) {
                finishTarget(entity);
            } else if (distanceSquared + 0.0625 < bestDistanceSquared) {
                bestDistanceSquared = distanceSquared;
                stuckTicks = 0;
            } else if (++stuckTicks >= 40) {
                finishTarget(entity);
            }
        } else if (idleTicks > 0) {
            idleTicks--;
        } else {
            chooseTarget(entity);
        }
        return true;
    }

    /**
     * Releases retained route and look state and randomizes the next rest.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        clearTarget(entity);
        random = null;
    }

    /**
     * Releases retained route and look state without changing per-entity pacing.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        clearTarget(entity);
    }

    /**
     * Samples one short or occasional medium 3D trip and publishes it once.
     */
    private void chooseTarget(EntityIntelligent entity) {
        var location = entity.getLocation();
        double heading = random.nextDouble(0, Math.PI * 2);
        double roll = random.nextDouble();
        double distance;
        if (roll < 0.70) {
            distance = random.nextDouble(2, Math.max(2.01, Math.min(range, 6)));
        } else if (roll < 0.95) {
            double upper = Math.max(6.01, Math.min(range, 10));
            double lower = Math.min(6, upper - 0.01);
            distance = random.nextDouble(lower, upper);
        } else {
            double lower = Math.min(10, range);
            double upper = range;
            distance = random.nextDouble(Math.min(lower, upper - 0.01), upper);
        }
        double y = random.nextDouble(-verticalRange, verticalRange);
        target = new Vector3d(
                location.x() + Math.cos(heading) * distance,
                location.y() + y,
                location.z() + Math.sin(heading) * distance
        );
        EntityControlHelper.setRouteTarget(entity, target);
        EntityControlHelper.setLookTarget(entity, target);
        stuckTicks = 0;
        bestDistanceSquared = location.distanceSquared(target);
    }

    /**
     * Completes the current trip and begins a variable rest.
     */
    private void finishTarget(EntityIntelligent entity) {
        clearTarget(entity);
        idleTicks = random.nextInt(10, restRange + 1);
    }

    /**
     * Removes only route and look references still owned by this roaming behavior.
     */
    private void clearTarget(EntityIntelligent entity) {
        boolean ownsLookTarget = entity.getLookTarget() == target;
        EntityControlHelper.removeRouteTarget(entity);
        if (ownsLookTarget) {
            EntityControlHelper.removeLookTarget(entity);
        }
        target = null;
        stuckTicks = 0;
        bestDistanceSquared = Double.MAX_VALUE;
    }
}
