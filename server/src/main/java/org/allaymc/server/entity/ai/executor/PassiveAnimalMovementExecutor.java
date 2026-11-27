package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.block.dto.Block;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.position.Position3i;
import org.allaymc.server.entity.ai.route.posevaluator.WalkingPosEvaluator;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.SplittableRandom;

/**
 * {@code PassiveAnimalMovementExecutor} supplies timed wandering and damage-escape
 * movement for Sheep, Cow, Pig, and Chicken. Its shared destination search
 * validates ground support and entity-sized clearance before requesting
 * ordinary A* routes, while translation remains owned by the shared movement
 * and physics pipeline.
 *
 * <p>
 * A wanderer starts with a short randomized activation pause, then alternates randomized rests with bounded trips.
 * Species profiles define distinct delays, distance ranges, speeds, local-adjustment chances, route timeouts, and water
 * preferences; a runtime-ID-seeded random stream varies choices between entities without shared mutable randomness.
 * Occasional short steps and full-range walks both use the same validated destination search and A* route pipeline, and
 * movement speed returns to the species' ordinary value when a route ends or the behavior stops.
 *
 * <p>
 * The panic variant stays active for a bounded recent-damage window and seeks one safe position farther away from a
 * same-dimension entity attacker when one is available. Reaching or failing to route to that position clears navigation
 * while the behavior remains in recovery until its deadline; a new accepted hit may select a new escape route. Both
 * variants publish movement intent through shared target memory and the existing route finder without writing velocity.
 * {@code WalkController} temporarily leaves recent damage motion to physics, then resumes steering after its recovery
 * interval ends; route rejection and damage recovery remain bounded and do not bypass normal physics.
 *
 * @author daoge_cmd
 */
public final class PassiveAnimalMovementExecutor implements BehaviorExecutor {

    /**
     * {@code PROGRESS_EPSILON_SQUARED} filters tiny progress, {@code TARGET_REACHED_DISTANCE_SQUARED} ends near arrivals,
     * and {@code MAX_DESTINATION_ATTEMPTS} bounds terrain searches. {@code MIN_ADJUSTMENT_DISTANCE} and
     * {@code ADJUSTMENT_SPEED_SCALE} keep local repositioning distinct from full-speed wandering.
     */
    private static final double PROGRESS_EPSILON_SQUARED = 0.0625;
    private static final double TARGET_REACHED_DISTANCE_SQUARED = 0.64;
    private static final int MAX_DESTINATION_ATTEMPTS = 12;
    private static final double MIN_ADJUSTMENT_DISTANCE = 0.75;
    private static final double ADJUSTMENT_SPEED_SCALE = 0.7;

    /**
     * {@code MAX_STUCK_TICKS}, {@code RETRY_IDLE_TICKS}, and {@code PANIC_DURATION_TICKS} bound route failure,
     * rejected-destination retry delay, and the damage-response window respectively.
     */
    private static final int MAX_STUCK_TICKS = 30;
    private static final int RETRY_IDLE_TICKS = 20;
    private static final int PANIC_DURATION_TICKS = 100;
    /**
     * Reuses walking support and clearance checks for every candidate across all animal profiles.
     */
    private static final WalkingPosEvaluator WALKING_POSITION_EVALUATOR = new WalkingPosEvaluator();

    /**
     * {@code Profile} supplies per-species pacing and destination constraints for passive-animal movement.
     */
    public enum Profile {
        /** Calm sheep favor pauses and only occasionally make a small adjustment. */
        SHEEP(0.09f, 0.25f, 3.0, 5.5, 7.0, 10.0, 12, 36, 35, 110, 75, true, 0.14, 1.5),
        /** Cows move at a relaxed pace with the longest recurring pauses. */
        COW(0.095f, 0.25f, 3.0, 6.0, 7.5, 11.0, 15, 42, 45, 135, 80, true, 0.12, 1.4),
        /** Pigs change position more often and choose the broadest adjustment steps. */
        PIG(0.10f, 0.29f, 3.5, 6.5, 8.0, 12.0, 10, 32, 22, 85, 80, true, 0.28, 1.8),
        /** Chickens make frequent short bursts and retain water-tolerant destination checks. */
        CHICKEN(0.11f, 0.25f, 2.5, 4.5, 6.0, 9.0, 8, 28, 18, 70, 60, false, 0.36, 1.4);

        // Speeds are blocks per control tick, distances are horizontal blocks, and all timing values use entity ticks.
        private final float wanderSpeed; // ordinary route speed
        private final float panicSpeed; // damage-response route speed
        private final double minDistance; // minimum ordinary destination radius
        private final double maxDistance; // maximum ordinary destination radius
        private final double minPanicDistance; // minimum escape destination radius
        private final double maxPanicDistance; // maximum escape destination radius
        private final int minInitialIdleTicks; // shortest first-activation pause
        private final int maxInitialIdleTicks; // longest first-activation pause
        private final int minIdleTicks; // shortest ordinary pause
        private final int maxIdleTicks; // longest ordinary pause
        private final int maxMoveTicks; // route movement timeout
        private final boolean avoidWater; // reject water support blocks
        private final double adjustmentChance; // probability of choosing a short repositioning step
        private final double maxAdjustmentDistance; // maximum short-step radius in blocks

        /**
         * Creates a species profile from movement speeds, ordinary and panic radii, idle bounds, route timeout, and
         * water policy. Adjustment probability and radius let each species add brief repositioning without duplicating
         * the route-selection implementation; callers use the named constants for stable animal-specific pacing.
         */
        Profile(float wanderSpeed, float panicSpeed, double minDistance, double maxDistance,
                double minPanicDistance, double maxPanicDistance,
                int minInitialIdleTicks, int maxInitialIdleTicks,
                int minIdleTicks, int maxIdleTicks, int maxMoveTicks, boolean avoidWater,
                double adjustmentChance, double maxAdjustmentDistance) {
            this.wanderSpeed = wanderSpeed;
            this.panicSpeed = panicSpeed;
            this.minDistance = minDistance;
            this.maxDistance = maxDistance;
            this.minPanicDistance = minPanicDistance;
            this.maxPanicDistance = maxPanicDistance;
            this.minInitialIdleTicks = minInitialIdleTicks;
            this.maxInitialIdleTicks = maxInitialIdleTicks;
            this.minIdleTicks = minIdleTicks;
            this.maxIdleTicks = maxIdleTicks;
            this.maxMoveTicks = maxMoveTicks;
            this.avoidWater = avoidWater;
            this.adjustmentChance = adjustmentChance;
            this.maxAdjustmentDistance = maxAdjustmentDistance;
        }
    }

    /**
     * {@code State} distinguishes waiting, routed movement, and a completed panic burst.
     */
    private enum State {
        /** Wait before choosing an ordinary destination. */
        IDLE,
        /** Follow the active route until arrival or failure. */
        MOVING,
        /** Remain stationary until the damage window expires. */
        RECOVERING
    }

    /**
     * {@code MoveStyle} selects a destination range and speed without changing the route pipeline.
     */
    private enum MoveStyle {
        /** Ordinary species-range wander. */
        WANDER,
        /** Low-speed local repositioning used between longer walks. */
        ADJUSTMENT,
        /** Damage escape routed away from the latest attacker when available. */
        PANIC
    }

    /**
     * {@code profile} controls species-specific speed, timing, water, and distance rules.
     */
    private final Profile profile;
    /**
     * {@code panicMode} selects damage-escape behavior instead of randomized wandering.
     */
    private final boolean panicMode;

    /**
     * {@code random} advances only on this entity's AI tick and is seeded once from its runtime ID.
     */
    private SplittableRandom random;

    private State state; // active idle, route, or panic-recovery phase
    private Vector3d currentTarget; // selected position for the active route
    private int stateTicks; // elapsed ticks in the current movement phase
    private int stuckTicks; // consecutive route ticks without progress
    private double bestDistanceSquared; // best horizontal route distance squared
    private boolean hadMoveDirection; // whether pathfinding published a segment
    // handledDamageTime prevents duplicate escape routes for one accepted damage timestamp.
    private long handledDamageTime = Long.MIN_VALUE;
    // panicEndTick bounds recovery even when escape routing fails or reaches its destination early.
    private long panicEndTick;
    // Heading history rejects immediate reversals; target history prevents choosing the same grid column twice.
    private double previousHeadingX; // prior accepted heading x component
    private double previousHeadingZ; // prior accepted heading z component
    private boolean hasPreviousHeading; // whether a prior route heading exists
    private int previousTargetX; // previous destination block x coordinate
    private int previousTargetZ; // previous destination block z coordinate
    private boolean hasPreviousTarget; // whether a previous destination exists

    /**
     * Creates an ordinary wander executor for the selected passive-animal profile.
     * The executor starts with a randomized pause and continues until a higher-priority behavior interrupts it.
     */
    public static PassiveAnimalMovementExecutor wandering(Profile profile) {
        return new PassiveAnimalMovementExecutor(profile, false);
    }

    /**
     * Creates a damage-response executor for the selected passive-animal profile.
     * Callers should gate it with a recent-damage evaluator and assign it higher priority than ordinary movement.
     */
    public static PassiveAnimalMovementExecutor panic(Profile profile) {
        return new PassiveAnimalMovementExecutor(profile, true);
    }

    /**
     * Creates a movement executor retaining its species profile and behavior purpose.
     * The private factory path keeps call sites explicit through {@code wandering} and {@code panic}.
     */
    private PassiveAnimalMovementExecutor(Profile profile, boolean panicMode) {
        this.profile = profile;
        this.panicMode = panicMode;
    }

    /**
     * Clears inherited route intent and initializes either a randomized idle state or an immediate escape attempt.
     * The movement speed is installed before route selection, and pitch control is disabled only while this behavior runs.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        clearTargets(entity);
        entity.setMovementSpeed(panicMode ? profile.panicSpeed : profile.wanderSpeed);
        entity.setPitchEnabled(false);
        stateTicks = 0;
        stuckTicks = 0;
        hadMoveDirection = false;
        currentTarget = null;
        if (panicMode) {
            beginPanic(entity);
        } else {
            state = State.IDLE;
            stateTicks = nextInitialIdleDuration(entity);
        }
    }

    /**
     * Advances the active movement state and reports whether this behavior remains eligible to execute.
     * Wandering never completes by itself; panic remains active through its damage window so it cannot repeatedly
     * restart short escape routes while the same hit is still recent.
     *
     * <p>
     * The behavior group invokes this method before route updates and controllers. A selected destination therefore
     * enters the normal asynchronous pathfinding pipeline, while route failure returns the animal to a quiet state.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        if (panicMode) {
            return executePanic(entity);
        }
        return executeWandering(entity);
    }

    /**
     * Clears this executor's route and look memories and restores normal species walking speed.
     * The reset prevents an interrupted local adjustment or panic route from leaking its reduced or elevated speed into
     * the behavior that takes control next.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        clearTargets(entity);
        // A short adjustment or panic route may have changed the shared speed before a higher-priority behavior stops it.
        entity.setMovementSpeed(profile.wanderSpeed);
        entity.setPitchEnabled(true);
        state = State.IDLE;
    }

    /**
     * Clears navigation and look intent before a higher-priority behavior takes control.
     * The normal species speed is restored before the replacement runs, so a non-movement behavior cannot inherit a
     * short-step or panic speed from this executor.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        onStop(entity);
    }

    /**
     * Runs the idle-to-destination cycle and returns to a randomized pause after arrival or route failure. The initial
     * pause is shorter than recurring rests, and a rejected destination schedules a retry rather than recalculating
     * terrain every tick. When a rest expires, one per-entity random roll selects either a species-range walk or a
     * lower-speed local adjustment; both choices pass through the same safe-position checks and route finder. Arrival,
     * route loss, stalling, and timeout clear movement intent before another rest begins, while higher-priority
     * behaviors can still interrupt the cycle.
     */
    private boolean executeWandering(EntityIntelligent entity) {
        if (state == State.IDLE) {
            if (--stateTicks > 0) {
                return true;
            }
            var style = randomFor(entity).nextDouble() < profile.adjustmentChance
                    ? MoveStyle.ADJUSTMENT
                    : MoveStyle.WANDER;
            var destination = chooseDestination(entity, style);
            if (destination == null) {
                stateTicks = RETRY_IDLE_TICKS;
                return true;
            }
            startMove(entity, destination, style);
            return true;
        }

        if (advanceMove(entity)) {
            clearTargets(entity);
            currentTarget = null;
            entity.setMovementSpeed(profile.wanderSpeed);
            state = State.IDLE;
            stateTicks = nextIdleDuration(entity);
        }
        return true;
    }

    /**
     * Maintains one flee destination during a recent-damage window and does not chase or repeatedly replace it.
     * A changed damage timestamp creates at most one new escape route and resets the deadline from the current entity
     * tick; expiry ends panic before route progress is processed. Arrival, route loss, and stalling clear movement intent
     * but keep recovery active until that deadline, preventing the same recent hit from starting repeated short escapes.
     * A later accepted hit can refresh the response because its timestamp differs from the handled event.
     */
    private boolean executePanic(EntityIntelligent entity) {
        if (entity.getLastDamageTime() != handledDamageTime) {
            beginPanic(entity);
        }
        if (entity.getTick() > panicEndTick) {
            return false;
        }
        if (state == State.MOVING && advanceMove(entity)) {
            clearTargets(entity);
            currentTarget = null;
            state = State.RECOVERING;
        }
        return true;
    }

    /**
     * Starts or refreshes one bounded escape response using the latest accepted damage source.
     * The stored damage timestamp deduplicates route selection, while the current tick establishes a finite recovery
     * deadline even when no destination is usable. A same-dimension entity attacker supplies an away heading; other
     * sources use randomized heading rather than inventing an attacker target. The destination search validates terrain
     * before installing route and look intent, and an unavailable route leaves the bounded recovery state active.
     */
    private void beginPanic(EntityIntelligent entity) {
        handledDamageTime = entity.getLastDamageTime();
        panicEndTick = entity.getTick() + PANIC_DURATION_TICKS;
        state = State.RECOVERING;
        clearTargets(entity);
        currentTarget = null;
        var destination = chooseDestination(entity, MoveStyle.PANIC);
        if (destination != null) {
            startMove(entity, destination, MoveStyle.PANIC);
        }
    }

    /**
     * Samples nearby block columns and returns a safe standing point for the selected movement style. Panic candidates
     * stay within a sixty-degree cone around a resolvable attacker-away heading; wander and adjustment candidates use
     * independent headings and their own distance bands. Each candidate's support and entity-sized clearance are
     * checked before its snapped horizontal displacement is revalidated, so block-grid rounding cannot silently make
     * an adjustment or escape too short or too long. Repeated columns and near-opposite wander headings are rejected,
     * and the bounded attempt count limits block reads to behavior transitions.
     */
    private Vector3d chooseDestination(EntityIntelligent entity, MoveStyle style) {
        var location = entity.getLocation();
        var random = randomFor(entity);
        var away = style == MoveStyle.PANIC ? findAwayDirection(entity) : null;
        double minDistance;
        double maxDistance;
        switch (style) {
            case WANDER -> {
                minDistance = profile.minDistance;
                maxDistance = profile.maxDistance;
            }
            case ADJUSTMENT -> {
                minDistance = MIN_ADJUSTMENT_DISTANCE;
                maxDistance = profile.maxAdjustmentDistance;
            }
            case PANIC -> {
                minDistance = profile.minPanicDistance;
                maxDistance = profile.maxPanicDistance;
            }
            default -> throw new IllegalStateException("Unsupported passive movement style: " + style);
        }
        double baseAngle = away == null ? random.nextDouble(Math.PI * 2) : Math.atan2(away.z, away.x);

        for (int attempt = 0; attempt < MAX_DESTINATION_ATTEMPTS; attempt++) {
            double angle = away == null
                    ? random.nextDouble(Math.PI * 2)
                    : baseAngle + random.nextDouble(-Math.PI / 3, Math.PI / 3);
            double distance = random.nextDouble(minDistance, maxDistance);
            int x = (int) Math.floor(location.x() + Math.cos(angle) * distance);
            int z = (int) Math.floor(location.z() + Math.sin(angle) * distance);
            if (hasPreviousTarget && x == previousTargetX && z == previousTargetZ) {
                continue;
            }

            var destination = findStandingPosition(entity, x, z);
            if (destination == null) {
                continue;
            }
            double dx = destination.x - location.x();
            double dz = destination.z - location.z();
            double distanceSquared = dx * dx + dz * dz;
            if (distanceSquared < minDistance * minDistance || distanceSquared > maxDistance * maxDistance) {
                continue;
            }

            double directionLength = Math.sqrt(distanceSquared);
            double directionX = dx / directionLength;
            double directionZ = dz / directionLength;
            if (away != null && directionX * away.x + directionZ * away.z <= 0) {
                continue;
            }
            if (style == MoveStyle.WANDER && hasPreviousHeading
                    && directionX * previousHeadingX + directionZ * previousHeadingZ < -0.5) {
                continue;
            }

            previousTargetX = x;
            previousTargetZ = z;
            hasPreviousTarget = true;
            previousHeadingX = directionX;
            previousHeadingZ = directionZ;
            hasPreviousHeading = true;
            return destination;
        }
        return null;
    }

    /**
     * Finds the highest safe support in the route finder's permitted local vertical range.
     * The walking evaluator checks the entity's full standing space, while profile water policy can reject otherwise
     * walkable water before the pathfinder receives a target.
     */
    private Vector3d findStandingPosition(EntityIntelligent entity, int x, int z) {
        int baseY = (int) Math.floor(entity.getLocation().y());
        var dimension = entity.getDimension();
        for (int offset = 1; offset >= -3; offset--) {
            int standingY = baseY + offset;
            int supportY = standingY - 1;
            var supportState = dimension.getBlockState(x, supportY, z);
            if (supportState == null) {
                continue;
            }
            var support = new Block(supportState, new Position3i(x, supportY, z, dimension));
            if (profile.avoidWater && support.getBlockType().hasBlockTag(BlockTags.WATER)) {
                continue;
            }
            if (!WALKING_POSITION_EVALUATOR.evaluate(entity, support)) {
                continue;
            }
            var data = support.getBlockStateData();
            double y = data.hasCollision()
                    ? supportY + data.collisionShape().unionAABB().maxY()
                    : standingY;
            return new Vector3d(x + 0.5, y, z + 0.5);
        }
        return null;
    }

    /**
     * Starts a route, records its initial distance, and applies the speed associated with its movement style.
     * Look intent follows the same destination, while translation remains under the route and physics pipeline; normal
     * speed is restored when the route ends or this behavior stops.
     */
    private void startMove(EntityIntelligent entity, Vector3d destination, MoveStyle style) {
        currentTarget = destination;
        state = State.MOVING;
        stateTicks = 0;
        stuckTicks = 0;
        hadMoveDirection = false;
        bestDistanceSquared = horizontalDistanceSquared(entity, destination);
        entity.setMovementSpeed(switch (style) {
            case WANDER -> profile.wanderSpeed;
            case ADJUSTMENT -> (float) (profile.wanderSpeed * ADJUSTMENT_SPEED_SCALE);
            case PANIC -> profile.panicSpeed;
        });
        EntityControlHelper.setRouteTarget(entity, destination);
        EntityControlHelper.setLookTarget(entity, destination);
    }

    /**
     * Returns whether the current move should end because it arrived, lost its route, stalled, or exceeded its time budget.
     * A destination can remain pending while the route finder works asynchronously, so a missing first segment is not
     * treated as failure until the route timeout expires. Once a segment has appeared, losing it ends the attempt;
     * otherwise measured horizontal progress resets the stuck counter and a bounded no-progress interval ends it.
     * This keeps delayed routes alive without allowing unreachable or blocked destinations to retain movement intent.
     */
    private boolean advanceMove(EntityIntelligent entity) {
        stateTicks++;
        if (currentTarget == null) {
            return true;
        }
        double distanceSquared = horizontalDistanceSquared(entity, currentTarget);
        if (distanceSquared <= TARGET_REACHED_DISTANCE_SQUARED) {
            return true;
        }

        boolean hasDirection = entity.hasMoveDirection();
        if (hadMoveDirection && !hasDirection) {
            return true;
        }
        if (hasDirection) {
            hadMoveDirection = true;
        }

        if (distanceSquared + PROGRESS_EPSILON_SQUARED < bestDistanceSquared) {
            bestDistanceSquared = distanceSquared;
            stuckTicks = 0;
        } else if (hadMoveDirection && ++stuckTicks >= MAX_STUCK_TICKS) {
            return true;
        }
        return stateTicks >= profile.maxMoveTicks;
    }

    /**
     * Returns a normalized horizontal direction away from an entity damage source when that source is usable.
     * Non-entity sources, self references, cross-dimension attackers, and coincident positions leave escape heading random.
     */
    private Vector3d findAwayDirection(EntityIntelligent entity) {
        DamageContainer damage = entity.getLastDamage();
        if (damage == null || !(damage.getAttacker() instanceof Entity attacker)
                || attacker == entity || attacker.getDimension() != entity.getDimension()) {
            return null;
        }
        var location = entity.getLocation();
        var attackerLocation = attacker.getLocation();
        double x = location.x() - attackerLocation.x();
        double z = location.z() - attackerLocation.z();
        double lengthSquared = x * x + z * z;
        if (lengthSquared < 0.0001) {
            return null;
        }
        double inverseLength = 1.0 / Math.sqrt(lengthSquared);
        return new Vector3d(x * inverseLength, 0, z * inverseLength);
    }

    /**
     * Clears movement and look memories before a later behavior selects new intent.
     * The behavior group invalidates cached route nodes and rejects pending results during its next route phase.
     */
    private void clearTargets(EntityIntelligent entity) {
        EntityControlHelper.removeRouteTarget(entity);
        EntityControlHelper.removeLookTarget(entity);
    }

    /**
     * Returns a randomized idle interval bounded by the selected species profile.
     */
    private int nextIdleDuration(EntityIntelligent entity) {
        return randomFor(entity).nextInt(profile.minIdleTicks, profile.maxIdleTicks + 1);
    }

    /**
     * Returns the shorter randomized pause used only when wandering first activates.
     */
    private int nextInitialIdleDuration(EntityIntelligent entity) {
        return randomFor(entity).nextInt(profile.minInitialIdleTicks, profile.maxInitialIdleTicks + 1);
    }

    /**
     * Returns this entity's lazily seeded random stream for repeatable, unsynchronized AI decisions.
     * Each behavior group owns its executor instance, so only the owning entity's serial AI tick advances this stream.
     */
    private SplittableRandom randomFor(EntityIntelligent entity) {
        if (random == null) {
            random = new SplittableRandom(entity.getRuntimeId());
        }
        return random;
    }

    /**
     * Returns squared horizontal distance without allocating an intermediate vector.
     */
    private static double horizontalDistanceSquared(EntityIntelligent entity, Vector3dc target) {
        var location = entity.getLocation();
        double dx = target.x() - location.x();
        double dz = target.z() - location.z();
        return dx * dx + dz * dz;
    }
}
