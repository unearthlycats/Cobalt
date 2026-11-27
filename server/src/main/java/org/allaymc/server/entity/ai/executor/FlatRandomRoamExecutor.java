package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3d;

import java.util.SplittableRandom;

import static org.allaymc.server.entity.ai.executor.EntityControlHelper.setLookTarget;
import static org.allaymc.server.entity.ai.executor.EntityControlHelper.setRouteTarget;

/**
 * {@code FlatRandomRoamExecutor} maintains one horizontal destination at a time for a timed or unlimited wandering
 * behavior. Destination distance and direction vary between accepted trips, while the existing route finder and
 * movement controllers remain responsible for reachability and translation.
 *
 * <p>
 * When immediate replacement is disabled, activation and completed trips are separated by a randomized rest whose
 * upper bound is {@code frequency}; accepted destinations are sampled mostly from short ranges, with occasional longer
 * walks. Progress tracking abandons exhausted routes without replacing a valid destination, and rejected water
 * candidates remain bounded by the retry limit. A per-entity random stream keeps both pacing and direction stable
 * between ticks, while optional water avoidance checks only the candidate's support block. Route cleanup removes look
 * memory only when it still references the route vector, preserving player attention owned by the core look behavior.
 *
 * @author daoge_cmd
 */
public class FlatRandomRoamExecutor implements BehaviorExecutor {

    /**
     * {@code TARGET_REACHED_DISTANCE_SQUARED} defines the horizontal arrival
     * radius for random destinations, allowing a new target before exact
     * coordinate equality is reached.
     */
    protected static final double TARGET_REACHED_DISTANCE_SQUARED = 1.0;
    /**
     * {@code MIN_PROGRESS_DISTANCE_SQUARED} sets the squared-distance
     * improvement needed to reset the stuck timer, filtering smaller changes in
     * distance from progress accounting.
     */
    protected static final double MIN_PROGRESS_DISTANCE_SQUARED = 0.0625;
    /**
     * {@code MAX_STUCK_TICKS} limits consecutive executions without sufficient
     * progress, allowing the executor to abandon a destination that no longer
     * produces useful movement.
     */
    protected static final int MAX_STUCK_TICKS = 40;
    // Distance bands favor brief repositioning, while heading continuation prevents identical straight-line trips.
    private static final double MIN_ROAM_DISTANCE = 2.0; // minimum destination radius in blocks
    private static final double SHORT_WALK_MAX_DISTANCE = 6.0; // upper boundary of common short walks
    private static final double MEDIUM_WALK_MAX_DISTANCE = 10.0; // upper boundary of occasional medium walks
    private static final double SHORT_WALK_CHANCE = 0.70; // probability of choosing the short band
    private static final double NON_LONG_WALK_CHANCE = 0.95; // cumulative probability before rare long walks
    private static final double HEADING_CONTINUATION_CHANCE = 0.55; // chance to turn from the prior heading
    private static final double MAX_HEADING_ADJUSTMENT_RADIANS = Math.PI / 2.0; // maximum continuous heading change

    /**
     * Roaming movement speed value.
     */
    protected final float speed;
    /**
     * Configured radius; sampling extends it by one block, with a two-block minimum.
     */
    protected final int maxRoamRange;
    /**
     * Upper bound for paced rests and source for short candidate-retry delays.
     */
    protected final int frequency;
    /**
     * Immediate target replacement flag.
     */
    protected final boolean calNextTargetImmediately;
    /**
     * Execution lifetime in ticks.
     */
    protected final int runningTime;
    /**
     * Candidate water rejection flag.
     */
    protected final boolean avoidWater;
    /**
     * Consecutive water rejection limit.
     */
    protected final int maxRetryTime;

    // durationTick limits activation lifetime. idleTicks tracks deliberate rests, while retryCount and stuckTick
    // track independent destination failure causes.
    /**
     * Execution ticks since activation.
     */
    protected int durationTick;
    /**
     * Remaining ticks before the next destination attempt during a deliberate rest.
     */
    protected int idleTicks;
    /**
     * Consecutive rejected water candidates.
     */
    protected int retryCount;
    /**
     * Executions without sufficient distance progress.
     */
    protected int stuckTick;
    /**
     * Best remaining squared target distance.
     */
    protected double bestDistanceSquared;
    /**
     * Movement direction previously observed flag.
     */
    protected boolean hadMoveDirection;
    /**
     * Accepted target tracking flag.
     */
    protected boolean hasTarget;
    /**
     * Random stream seeded once from the owning entity's runtime ID.
     */
    protected SplittableRandom random;
    /**
     * Heading in radians for the most recently accepted destination.
     */
    protected double previousHeading;
    /**
     * Whether a previous accepted destination supplies a heading for the next trip.
     */
    protected boolean hasPreviousHeading;

    /**
     * Creates a roaming executor retaining the supplied movement and candidate settings.
     * When immediate replacement is disabled, {@code frequency} bounds randomized idle rests and rejected-candidate
     * delays; nonpositive values use one tick. A nonpositive {@code runningTime} permits unlimited execution, while a
     * nonpositive {@code maxRetryTime} prevents destinations from being accepted.
     */
    public FlatRandomRoamExecutor(float speed, int maxRoamRange, int frequency,
                                  boolean calNextTargetImmediately, int runningTime,
                                  boolean avoidWater, int maxRetryTime) {
        this.speed = speed;
        this.maxRoamRange = maxRoamRange;
        this.frequency = frequency;
        this.calNextTargetImmediately = calNextTargetImmediately;
        this.runningTime = runningTime;
        this.avoidWater = avoidWater;
        this.maxRetryTime = maxRetryTime;
    }

    /**
     * Creates roaming with immediate destination replacement and a hundred-tick lifetime. Water avoidance is disabled,
     * the water retry limit is ten, and the supplied range and speed remain in effect; {@code frequency} bounds retry
     * delay if an immediate candidate is rejected.
     */
    public FlatRandomRoamExecutor(float speed, int maxRoamRange, int frequency) {
        this(speed, maxRoamRange, frequency, true, 100, false, 10);
    }

    /**
     * Resets progress and retry tracking, installs roaming speed, and disables pitch. Immediate roaming attempts a
     * destination now; paced roaming begins with a randomized rest and does not create movement intent during that wait.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        durationTick = 0;
        idleTicks = 0;
        retryCount = 0;
        stuckTick = 0;
        bestDistanceSquared = Double.MAX_VALUE;
        hadMoveDirection = false;
        hasTarget = false;
        entity.setMovementSpeed(speed);
        entity.setPitchEnabled(false);
        if (calNextTargetImmediately) {
            findNewTarget(entity);
        } else {
            idleTicks = nextIdleDuration(entity);
        }
    }

    /**
     * Updates roaming progress and chooses another destination when needed. Arrival, route exhaustion, and a stuck
     * destination clear route intent and release its look target only if that value remains route-owned; paced roaming
     * then waits before sampling a replacement.
     *
     * <p>
     * Immediate replacement attempts a candidate whenever no target is tracked. Otherwise, {@code frequency} bounds
     * randomized rests between completed or abandoned trips, and a short retry delay separates rejected candidates.
     * Water rejections preserve their count across attempts until a destination succeeds. A nonpositive lifetime runs
     * indefinitely; a positive lifetime includes executions whose incremented timer does not exceed that limit.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        durationTick++;
        var moveTarget = entity.getMoveTarget();
        if (moveTarget != null) {
            var loc = entity.getLocation();
            double dx = moveTarget.x() - loc.x();
            double dz = moveTarget.z() - loc.z();
            double distanceSquared = dx * dx + dz * dz;
            if (entity.hasMoveDirection()) {
                hadMoveDirection = true;
            }
            if (distanceSquared < TARGET_REACHED_DISTANCE_SQUARED) {
                finishTarget(entity);
            } else if (hadMoveDirection && !entity.hasMoveDirection()) {
                // Losing a direction after movement began signals route exhaustion
                // before arrival. Abandon it so later attempts can seek another target.
                finishTarget(entity);
            } else if (distanceSquared + MIN_PROGRESS_DISTANCE_SQUARED < bestDistanceSquared) {
                bestDistanceSquared = distanceSquared;
                stuckTick = 0;
            } else if (++stuckTick >= MAX_STUCK_TICKS) {
                // Only sufficient distance improvements reset stuckTick. Repeated small
                // or absent changes eventually abandon this destination and permit another attempt.
                finishTarget(entity);
            }
        }

        if (!hasTarget) {
            if (calNextTargetImmediately) {
                findNewTarget(entity);
            } else if (idleTicks > 0) {
                idleTicks--;
            } else {
                findNewTarget(entity);
                if (!hasTarget) {
                    idleTicks = retryDelay();
                    if (retryCount >= maxRetryTime) {
                        retryCount = 0;
                        idleTicks = nextIdleDuration(entity);
                    }
                }
            }
        }

        return runningTime <= 0 || durationTick <= runningTime;
    }

    /**
     * Abandons the roaming destination and enables pitch for later behaviors. Cleanup clears route intent and releases
     * look memory only if the route still owns it; the roaming speed remains installed for the next behavior.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        abandonTarget(entity);
        entity.setPitchEnabled(true);
    }

    /**
     * Abandons the roaming destination and enables pitch for later behaviors. Cleanup clears route intent and releases
     * look memory only if the route still owns it; the roaming speed remains installed for the next behavior.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        abandonTarget(entity);
        entity.setPitchEnabled(true);
    }

    /**
     * Attempts one random horizontal destination unless the water rejection limit has been reached. One radius and
     * heading are sampled when a trip begins, and the selected point remains unchanged until arrival or route failure.
     * Short walks are selected most often, medium walks less often, and the longest band only occasionally; the
     * previous heading influences some later trips without forcing a fixed patrol. Optional water rejection checks the
     * candidate's support block and leaves route validation to the existing pathfinder.
     */
    protected void findNewTarget(EntityIntelligent entity) {
        if (retryCount >= maxRetryTime) {
            return;
        }

        var loc = entity.getLocation();
        var source = randomFor(entity);
        double heading = nextHeading(source);
        double distance = nextDistance(source);
        double targetX = loc.x() + Math.cos(heading) * distance;
        double targetZ = loc.z() + Math.sin(heading) * distance;
        double targetY = loc.y();

        if (avoidWater) {
            var dimension = entity.getDimension();
            var blockBelow = dimension.getBlockState(
                    (int) Math.floor(targetX),
                    (int) Math.floor(targetY) - 1,
                    (int) Math.floor(targetZ)
            );
            if (blockBelow != null && blockBelow.getBlockType().hasBlockTag(BlockTags.WATER)) {
                // Reject only this candidate; execute applies a bounded retry delay before another block check.
                retryCount++;
                return;
            }
        }

        var target = new Vector3d(targetX, targetY, targetZ);
        setRouteTarget(entity, target);
        setLookTarget(entity, target);
        hasTarget = true;
        stuckTick = 0;
        bestDistanceSquared = entity.getLocation().distanceSquared(targetX, targetY, targetZ);
        hadMoveDirection = false;
        idleTicks = 0;
        retryCount = 0;
        previousHeading = heading;
        hasPreviousHeading = true;
    }

    /**
     * Ends the current trip and schedules its next rest when immediate replacement is disabled.
     * Route cleanup delegates to {@code abandonTarget}, which removes look memory only while it still references the
     * route vector. This identity guard preserves player or ambient attention written by the core behavior later in the
     * same AI tick. Paced roaming stores a new rest after cleanup, while immediate mode leaves scheduling to its caller.
     */
    private void finishTarget(EntityIntelligent entity) {
        abandonTarget(entity);
        if (!calNextTargetImmediately) {
            idleTicks = nextIdleDuration(entity);
        }
    }

    /**
     * Clears route intent and resets local progress tracking. Look memory is cleared only while it still references this
     * route's target, because a core ambient-look behavior may have replaced that value without changing navigation.
     * The method captures the route reference before clearing movement memory, then compares that reference by identity
     * with the current look target. This ordering lets completion and interruption release navigation without erasing a
     * newer player or ambient glance that the core behavior published earlier in the same AI tick.
     */
    protected void abandonTarget(EntityIntelligent entity) {
        var routeTarget = entity.getMoveTarget();
        boolean ownsLookTarget = entity.getLookTarget() == routeTarget;
        EntityControlHelper.removeRouteTarget(entity);
        if (ownsLookTarget) {
            EntityControlHelper.removeLookTarget(entity);
        }
        hasTarget = false;
        stuckTick = 0;
        bestDistanceSquared = Double.MAX_VALUE;
        hadMoveDirection = false;
    }

    /**
     * Selects one trip radius from weighted distance bands, capped at the larger of two blocks or the configured
     * maximum.
     * Seventy percent of rolls favor a two-to-six-block walk; the next twenty-five percent select six-to-ten blocks
     * when the configured range allows that band. The remaining five percent select ten blocks up to the configured
     * cap, producing rare longer trips without ever sampling beyond thirteen blocks for the Zombie's configured range.
     *
     * <p>
     * Smaller configured ranges collapse the unavailable upper bands rather than producing invalid random bounds.
     * The minimum radius remains two blocks for valid Zombie settings, and a range too small to contain that radius is
     * raised to the minimum so this roaming profile never selects a trivial zero-distance destination.
     */
    private double nextDistance(SplittableRandom source) {
        double maximumDistance = Math.max(MIN_ROAM_DISTANCE, maxRoamRange + 1.0);
        double band = source.nextDouble();
        if (maximumDistance <= SHORT_WALK_MAX_DISTANCE || band < SHORT_WALK_CHANCE) {
            return maximumDistance <= MIN_ROAM_DISTANCE
                    ? MIN_ROAM_DISTANCE
                    : source.nextDouble(MIN_ROAM_DISTANCE, Math.min(SHORT_WALK_MAX_DISTANCE, maximumDistance));
        }
        if (maximumDistance <= MEDIUM_WALK_MAX_DISTANCE || band < NON_LONG_WALK_CHANCE) {
            return source.nextDouble(
                    Math.min(SHORT_WALK_MAX_DISTANCE, maximumDistance),
                    Math.min(MEDIUM_WALK_MAX_DISTANCE, maximumDistance)
            );
        }
        return source.nextDouble(MEDIUM_WALK_MAX_DISTANCE, maximumDistance);
    }

    /**
     * Chooses either a bounded turn from the previous route heading or a direction anywhere around the entity. The
     * continuity roll prevents every trip from becoming unrelated, while the independent full-circle alternative keeps
     * the Zombie from marching indefinitely along one heading. Both values are sampled once per accepted destination,
     * so route following receives a stable goal instead of changing steering input on every AI tick.
     */
    private double nextHeading(SplittableRandom source) {
        if (hasPreviousHeading && source.nextDouble() < HEADING_CONTINUATION_CHANCE) {
            return previousHeading + source.nextDouble(
                    -MAX_HEADING_ADJUSTMENT_RADIANS, MAX_HEADING_ADJUSTMENT_RADIANS
            );
        }
        return source.nextDouble(0.0, Math.PI * 2.0);
    }

    /**
     * Returns an inclusive randomized rest between one third of the configured maximum and that maximum.
     * Nonpositive frequency values use a one-tick maximum, and every duration comes from the same entity-owned stream
     * as route choices so it remains stable without sharing mutable randomness between Zombies.
     */
    private int nextIdleDuration(EntityIntelligent entity) {
        var source = randomFor(entity);
        int maximum = Math.max(1, frequency);
        int minimum = Math.max(1, maximum / 3);
        return source.nextInt(minimum, maximum + 1);
    }

    /**
     * Returns a retry pause between one and ten AI ticks after a rejected destination.
     * The configured frequency scales this delay down so repeated water checks remain bounded without imposing a full
     * roaming rest after each rejected support block.
     */
    private int retryDelay() {
        return Math.max(1, Math.min(10, Math.max(1, frequency / 10)));
    }

    /**
     * Returns this entity's lazily seeded random stream for repeatable roaming decisions.
     * The executor retains that stream across idle and movement states, so destinations and pauses advance one
     * deterministic sequence rather than allocating generators or sharing a cross-entity random source.
     */
    private SplittableRandom randomFor(EntityIntelligent entity) {
        if (random == null) {
            random = new SplittableRandom(entity.getRuntimeId());
        }
        return random;
    }
}
