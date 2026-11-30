package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.MathUtils;
import org.joml.Vector3d;
import org.joml.primitives.AABBd;

import java.util.SplittableRandom;

/**
 * {@code PassiveAnimalIdleLookExecutor} schedules brief independent head-look actions for farm animals.
 * It keeps ambient attention separate from movement intent, so scheduled looks change neither route nor body position
 * and never write velocity.
 *
 * <p>
 * Each species has its own initial delay, recurring interval, action duration, and chance of looking toward a player
 * or another nearby living entity. A runtime-ID-seeded random stream gives each executor an independent schedule and
 * attention choice. Player observations reuse nearest-player memory and keep following the selected player's current
 * position during a glance; other living targets come from the physics engine's spatial AABB index, avoiding a scan of
 * all entities in the dimension. Missing targets fall back to a short random look direction, with optional
 * horizontal-only glances for registrations whose body pitch must remain neutral.
 * Existing look targets remain authoritative, and this executor clears a target only while its own target reference
 * still occupies memory.
 *
 * <p>
 * The behavior group invokes this executor in its parallel AI phase, when the physics tree is stable for read-only
 * queries. Entity movement and physics remain owned by the route, walk-controller, and physics pipeline; this
 * executor only publishes a short-lived look target and lets {@code LookController} rotate the separate head yaw.
 * Active movement targets suspend ambient actions so the executor cannot replace a route's own look direction.
 *
 * @author daoge_cmd
 */
public final class PassiveAnimalIdleLookExecutor implements BehaviorExecutor {

    /**
     * {@code LOOK_RANGE} limits player and nearby-entity attention in blocks, while {@code RANDOM_LOOK_DISTANCE}
     * gives a fallback head direction a stable target point when no living observation is selected.
     */
    private static final double LOOK_RANGE = 8.0; // maximum attention radius in blocks
    // Squared radius avoids square roots during target eligibility checks.
    private static final double LOOK_RANGE_SQUARED = LOOK_RANGE * LOOK_RANGE;
    private static final double RANDOM_LOOK_DISTANCE = 4.0; // fallback target-point distance in blocks

    /**
     * {@code Profile} supplies independent head-look pacing and selection probabilities for each supported species.
     */
    public enum Profile {
        /** Sheep look calmly and pause longest between glances. */
        SHEEP(5, 18, 35, 90, 12, 36, 0.25, 0.15),
        /** Cows use relaxed looks with the longest intervals. */
        COW(6, 20, 40, 100, 14, 40, 0.25, 0.15),
        /** Pigs glance more often than grazing species. */
        PIG(4, 15, 28, 75, 12, 32, 0.30, 0.20),
        /** Chickens use brief looks and the shortest pauses. */
        CHICKEN(3, 12, 24, 65, 10, 28, 0.30, 0.20);

        // Every duration uses entity ticks; the probabilities are independent selection chances per look action.
        final int minInitialDelayTicks; // shortest first-look delay
        final int maxInitialDelayTicks; // longest first-look delay
        final int minIntervalTicks; // shortest recurring delay
        final int maxIntervalTicks; // longest recurring delay
        final int minDurationTicks; // shortest look action
        final int maxDurationTicks; // longest look action
        final double playerLookChance; // nearest-player selection probability
        final double nearbyEntityLookChance; // nearby non-player selection probability

        /**
         * Creates a species profile with initial and recurring timing bounds, an action duration, and two target chances.
         */
        Profile(int minInitialDelayTicks, int maxInitialDelayTicks, int minIntervalTicks, int maxIntervalTicks,
                int minDurationTicks, int maxDurationTicks, double playerLookChance, double nearbyEntityLookChance) {
            this.minInitialDelayTicks = minInitialDelayTicks;
            this.maxInitialDelayTicks = maxInitialDelayTicks;
            this.minIntervalTicks = minIntervalTicks;
            this.maxIntervalTicks = maxIntervalTicks;
            this.minDurationTicks = minDurationTicks;
            this.maxDurationTicks = maxDurationTicks;
            this.playerLookChance = playerLookChance;
            this.nearbyEntityLookChance = nearbyEntityLookChance;
        }
    }

    /**
     * {@code profile} controls species-specific look timing and attention selection.
     */
    private final Profile profile;

    /**
     * Whether random fallback glances keep the target at eye height.
     */
    private final boolean horizontalOnly;

    /**
     * {@code random} belongs to this entity's executor and is seeded lazily from its runtime ID.
     */
    private SplittableRandom random;
    private int ticksUntilNextLook; // inactive ticks remaining before another look action
    private int activeLookTicks; // ticks remaining in the current look action
    // activeLookTarget is cleared only while the identical reference remains in LOOK_TARGET memory.
    private Vector3d activeLookTarget;
    private long activeLookPlayerId; // selected player's runtime ID while a player glance is active
    private boolean trackingPlayer; // whether the active target follows a player instead of a fixed point

    /**
     * Creates an idle-look executor using the supplied species profile and its ordinary three-dimensional fallback.
     * Animal registrations that require horizontal-only idle glances should use the overload with
     * {@code horizontalOnly} enabled.
     *
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    public PassiveAnimalIdleLookExecutor(Profile profile) {
        this(profile, false);
    }

    /**
     * Creates an idle-look executor using the supplied species profile and fallback direction policy.
     * Horizontal-only mode keeps random look targets at eye height; player and entity observations still use their
     * actual eye positions, leaving body-pitch policy to the configured look controller.
     *
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    public PassiveAnimalIdleLookExecutor(Profile profile, boolean horizontalOnly) {
        this.profile = java.util.Objects.requireNonNull(profile, "profile");
        this.horizontalOnly = horizontalOnly;
    }

    /**
     * Starts with a species-specific randomized delay without claiming or clearing shared look memory.
     * The executor seeds its private random stream from the entity runtime ID, clears only local player-tracking state,
     * then schedules the first look earlier than recurring looks so a newly spawned animal can show ambient attention.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        activeLookTicks = 0;
        activeLookTarget = null;
        activeLookPlayerId = 0;
        trackingPlayer = false;
        ticksUntilNextLook = randomInclusive(entity, profile.minInitialDelayTicks, profile.maxInitialDelayTicks);
    }

    /**
     * Advances one scheduled look action and reports whether ambient behavior remains active.
     * Movement targets suspend the countdown without changing route attention; stationary actions select one player,
     * nearby living entity, or random direction, then release only their own look target before another delay. A
     * selected player is resolved by runtime ID and its eye position is refreshed while the look remains active.
     *
     * <p>
     * The active vector remains the same object while player coordinates change, preserving identity-based ownership in
     * {@code LOOK_TARGET}. A removed or distant player ends the glance and schedules another randomized interval;
     * another behavior's replacement target is left untouched.
     *
     * <p>
     * The nearest-player ID comes from the existing periodic sensor, while a non-player query is issued only when the
     * selection roll requests that category. Each target is converted to an eye-height point for the look controller,
     * and the executor never changes movement memory or velocity.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        var memory = entity.getMemoryStorage();
        if (memory.get(MemoryTypes.MOVE_TARGET) != null) {
            return true;
        }

        if (activeLookTicks > 0) {
            if (memory.get(MemoryTypes.LOOK_TARGET) != activeLookTarget) {
                activeLookTicks = 0;
                activeLookTarget = null;
                activeLookPlayerId = 0;
                trackingPlayer = false;
                ticksUntilNextLook = randomInclusive(entity, profile.minIntervalTicks, profile.maxIntervalTicks);
                return true;
            }
            if (trackingPlayer) {
                var player = findActivePlayer(entity);
                if (player == null) {
                    EntityControlHelper.removeLookTarget(entity);
                    activeLookTicks = 0;
                    activeLookTarget = null;
                    activeLookPlayerId = 0;
                    trackingPlayer = false;
                    ticksUntilNextLook = randomInclusive(entity, profile.minIntervalTicks, profile.maxIntervalTicks);
                    return true;
                }
                updateActivePlayerTarget(player);
            }
            if (--activeLookTicks == 0) {
                EntityControlHelper.removeLookTarget(entity);
                activeLookTarget = null;
                activeLookPlayerId = 0;
                trackingPlayer = false;
                ticksUntilNextLook = randomInclusive(entity, profile.minIntervalTicks, profile.maxIntervalTicks);
            }
            return true;
        }

        if (memory.get(MemoryTypes.LOOK_TARGET) != null) {
            return true;
        }

        if (--ticksUntilNextLook > 0) {
            return true;
        }

        double selectionRoll = randomFor(entity).nextDouble();
        activeLookTarget = chooseTarget(entity, selectionRoll);
        EntityControlHelper.setLookTarget(entity, activeLookTarget);
        activeLookTicks = randomInclusive(entity, profile.minDurationTicks, profile.maxDurationTicks);
        return true;
    }

    /**
     * Clears this executor's look target and timer when a higher-priority behavior takes control.
     * The behavior group starts the replacement after interruption cleanup, allowing its own target to remain authoritative.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        stopLooking(entity);
    }

    /**
     * Clears the look target when the behavior group stops this executor.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        stopLooking(entity);
    }

    /**
     * Selects an eligible nearby target for the supplied probability roll, or returns a random direction when none qualifies.
     * Player observations resolve through nearest-player memory and retain the selected runtime ID so later executions
     * refresh that player's current eye position. Non-player candidates use the indexed query only when their
     * probability interval is selected and remain fixed at the sampled eye position; values outside {@code [0, 1)} are
     * not produced by the executor's random source.
     *
     * <p>
     * Player identity and coordinates are kept separately because the look vector is mutable but the selected entity may
     * move during the action. The caller stores the returned vector in shared memory, and later ticks update that same
     * reference instead of replacing it; this lets ownership checks distinguish ambient refreshes from another
     * behavior taking control.
     */
    Vector3d chooseTarget(EntityIntelligent entity, double selectionRoll) {
        trackingPlayer = false;
        activeLookPlayerId = 0;
        if (selectionRoll < profile.playerLookChance) {
            var player = findNearestPlayer(entity);
            if (player != null) {
                trackingPlayer = true;
                activeLookPlayerId = player.getRuntimeId();
                return eyePosition(player);
            }
        } else if (selectionRoll < profile.playerLookChance + profile.nearbyEntityLookChance) {
            var nearbyEntity = findNearestLivingEntity(entity);
            if (nearbyEntity != null) {
                return eyePosition(nearbyEntity);
            }
        }

        return randomLookTarget(entity);
    }

    /**
     * Resolves the selected player again and rejects observations that are no longer alive or nearby.
     * The retained runtime ID keeps a moving player as the subject of one glance even if the nearest-player sensor
     * selects another entity; current-dimension lookup also prevents a removed or transferred player leaving stale
     * coordinates in look memory.
     */
    private EntityPlayer findActivePlayer(EntityIntelligent entity) {
        var candidate = entity.getDimension().getEntityManager().getEntity(activeLookPlayerId);
        if (!(candidate instanceof EntityPlayer player) || player.isDead()) {
            return null;
        }
        return isWithinLookRange(entity, player) ? player : null;
    }

    /**
     * Refreshes the active look point without replacing its shared-memory reference.
     * Updating the current vector keeps {@code LOOK_TARGET} identity checks valid while the selected player moves.
     * Replacing the vector would make {@code execute} mistake its own refresh for a higher-priority behavior and stop
     * tracking after one tick. The player supplies current position and eye height during each stationary execution;
     * route movement still suspends this executor before the refresh, and {@code LookController} consumes the updated
     * coordinates later in the same behavior-group tick.
     */
    private void updateActivePlayerTarget(EntityPlayer player) {
        var location = player.getLocation();
        activeLookTarget.set(location.x(), location.y() + player.getEyeHeight(), location.z());
    }

    /**
     * Resolves the cached nearest-player ID and rejects stale or out-of-range observations.
     * The sensor supplies IDs rather than entity references, so resolution occurs against this entity's current dimension.
     */
    private EntityPlayer findNearestPlayer(EntityIntelligent entity) {
        var playerId = entity.getMemoryStorage().get(MemoryTypes.NEAREST_PLAYER);
        if (playerId == null) {
            return null;
        }

        var candidate = entity.getDimension().getEntityManager().getEntity(playerId);
        if (!(candidate instanceof EntityPlayer player) || player.isDead()) {
            return null;
        }
        return isWithinLookRange(entity, player) ? player : null;
    }

    /**
     * Returns the nearest non-player living entity inside the indexed look volume.
     * The query expands the animal's current location by the configured radius, then filters overlap candidates to
     * living, non-player, non-self entities and compares their three-dimensional squared distances. The physics engine
     * indexes entity bounds, so this avoids traversing the complete dimension entity map.
     *
     * <p>
     * The behavior group queries during its parallel phase, before the entity manager advances physics and updates
     * indexed bounds. This read-only ordering keeps concurrent spatial queries stable; callers must retain that phase
     * ordering if they move this query to another AI lifecycle point.
     */
    private EntityLiving findNearestLivingEntity(EntityIntelligent entity) {
        var location = entity.getLocation();
        var bounds = new AABBd(
                location.x() - LOOK_RANGE, location.y() - LOOK_RANGE, location.z() - LOOK_RANGE,
                location.x() + LOOK_RANGE, location.y() + LOOK_RANGE, location.z() + LOOK_RANGE
        );
        var candidates = entity.getDimension().getEntityManager().getPhysicsService().computeCollidingEntities(bounds);
        EntityLiving nearest = null;
        double nearestDistanceSquared = LOOK_RANGE_SQUARED;

        for (var candidate : candidates) {
            if (candidate == entity || candidate.isDead() || candidate instanceof EntityPlayer
                    || !(candidate instanceof EntityLiving living)) {
                continue;
            }
            var candidateLocation = candidate.getLocation();
            double distanceSquared = location.distanceSquared(candidateLocation);
            if (distanceSquared < nearestDistanceSquared) {
                nearestDistanceSquared = distanceSquared;
                nearest = living;
            }
        }

        return nearest;
    }

    /**
     * Returns whether a living target's feet position is within the configured three-dimensional look radius.
     */
    private static boolean isWithinLookRange(EntityIntelligent entity, Entity target) {
        return entity.getLocation().distanceSquared(target.getLocation()) <= LOOK_RANGE_SQUARED;
    }

    /**
     * Creates an eye-height look point from a target entity's current location.
     */
    private static Vector3d eyePosition(Entity target) {
        var location = target.getLocation();
        return new Vector3d(location.x(), location.y() + target.getEyeHeight(), location.z());
    }

    /**
     * Creates a short point in a randomized direction relative to the animal's current body yaw.
     * The bounded offsets keep idle glances near the forward hemisphere instead of commanding repeated full turns.
     * Horizontal-only mode fixes the point at eye height so controllers consuming target elevation cannot tilt the body.
     */
    private Vector3d randomLookTarget(EntityIntelligent entity) {
        var random = randomFor(entity);
        var location = entity.getLocation();
        double yaw = location.yaw() + random.nextDouble(-65.0, 65.0);
        double pitch = horizontalOnly ? 0.0 : random.nextDouble(-8.0, 8.0);
        var direction = MathUtils.getDirectionVector(yaw, pitch);
        return new Vector3d(
                location.x() + direction.x() * RANDOM_LOOK_DISTANCE,
                location.y() + entity.getEyeHeight() + direction.y() * RANDOM_LOOK_DISTANCE,
                location.z() + direction.z() * RANDOM_LOOK_DISTANCE
        );
    }

    /**
     * Clears only this executor's look target and resets its action timer.
     * A different reference means another behavior now owns look memory and must not be cleared here.
     */
    private void stopLooking(EntityIntelligent entity) {
        if (activeLookTarget != null && entity.getMemoryStorage().get(MemoryTypes.LOOK_TARGET) == activeLookTarget) {
            EntityControlHelper.removeLookTarget(entity);
        }
        activeLookTarget = null;
        activeLookPlayerId = 0;
        trackingPlayer = false;
        activeLookTicks = 0;
    }

    /**
     * Returns an integer uniformly selected from the inclusive timing bounds using this entity's random stream.
     */
    private int randomInclusive(EntityIntelligent entity, int minimum, int maximum) {
        return randomFor(entity).nextInt(minimum, maximum + 1);
    }

    /**
     * Returns this entity's lazily seeded random stream for independent ambient decisions.
     * The behavior group owns one executor per entity and advances it serially, so the stream needs no shared
     * synchronization and cannot align all same-species entities on one global random sequence.
     */
    private SplittableRandom randomFor(EntityIntelligent entity) {
        if (random == null) {
            random = new SplittableRandom(entity.getRuntimeId());
        }
        return random;
    }
}
