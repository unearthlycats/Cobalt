package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityItem;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.item.data.ItemTags;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.allaymc.server.component.ComponentClass;
import org.allaymc.server.entity.ai.sensor.FoxPreySensor;
import org.allaymc.server.entity.component.FoxPouncePhysicsComponentImpl;
import org.joml.Vector3d;
import org.joml.primitives.AABBdc;

import java.util.Objects;

/**
 * {@code FoxPounceExecutor} coordinates fox prey pursuit, pouncing, landing recovery, and close-range melee. The
 * {@code FoxPreySensor} supplies prey or food targets, while this executor owns movement, facing, pose metadata, and
 * attack timing. Facing retains continuous yaw values across signed boundaries so movement packets preserve the short
 * turn selected by the executor.
 *
 * <p>
 * Prey inside six blocks is approached slowly with Bedrock stalking metadata, while collision-box separation
 * distinguishes pursuit from direct bite reach. Pounce preparation synchronizes interested metadata before physics
 * takes the Fox airborne. The bundled resource pack overrides the stock high-frequency wiggle transform and follows
 * the physics trajectory across body, head, tail, and leg bones.
 *
 * <p>
 * A leap replaces velocity through the normal cancellable motion setter and remains active until physics reports
 * committed ground contact. The vertical impulse follows ordinary gravity and reaches an approximately five-block
 * apex; the horizontal impulse is solved for the prey's descending collision window and includes launch-surface
 * friction, so a stationary target is not missed by a fixed-distance dash. No movement controller supplies another
 * impulse during flight. Pounce contact applies one point of damage at most once, while a direct bite retains its
 * separate three-point damage and cooldown. Fox-specific physics clears pounce descent at the first landing, then
 * leaves ordinary falls unchanged; landing recovery precedes target re-evaluation.
 */
public class FoxPounceExecutor implements BehaviorExecutor {

    /**
     * Phases that keep approach, leap, landing, recovery, and biting mutually exclusive.
     */
    private enum Phase {
        /**
         * Target remains beyond pounce range.
         */
        APPROACH,
        /**
         * Fox waits before a close-range leap.
         */
        PREPARING_POUNCE,
        /**
         * Physics owns the launched fox's trajectory.
         */
        AIRBORNE,
        /**
         * Physics has committed ground contact.
         */
        LANDING,
        /**
         * Fox pauses before choosing its next action.
         */
        RECOVERY,
        /**
         * Fox approaches nearby prey until its collision boxes enter bite range.
         */
        MELEE_APPROACH,
        /**
         * Fox holds its stalking pose before its first bite.
         */
        MELEE_PREPARATION,
        /**
         * Fox applies one ordinary close-range bite.
         */
        MELEE_ATTACK,
        /**
         * Fox waits between accepted melee attempts.
         */
        MELEE_COOLDOWN
    }

    /**
     * Maximum squared center distance for pounce preparation, in squared blocks.
     */
    private static final double POUNCE_DISTANCE_SQUARED = 3.25 * 3.25;
    /**
     * Distance within which the fox slows into its visible stalking approach, in squared blocks.
     */
    private static final double STALK_APPROACH_DISTANCE_SQUARED = 6 * 6;
    /**
     * Maximum squared world-space gap between collision boxes for a bite, in squared blocks.
     */
    private static final double MELEE_REACH_SQUARED = 1.0 * 1.0;
    /**
     * Close pursuit radius that keeps a nearby target from triggering a leap.
     */
    private static final double MELEE_APPROACH_REACH_SQUARED = 1.5 * 1.5;
    /**
     * Larger squared box gap that releases close-melee pursuit after target separation.
     */
    private static final double MELEE_EXIT_REACH_SQUARED = 2.0 * 2.0;
    /**
     * Maximum squared world-space gap for one pounce contact.
     */
    private static final double POUNCE_HIT_REACH_SQUARED = 0.35 * 0.35;
    /**
     * Maximum squared center distance at which a Fox consumes a dropped food item.
     */
    private static final double FOOD_PICKUP_DISTANCE_SQUARED = 1.5 * 1.5;
    /**
     * Minimum preparation duration before a grounded pounce begins.
     */
    private static final int STALK_DURATION_TICKS = 20;
    /**
     * Cooldown after the fox lands from a leap, in behavior ticks.
     */
    private static final int POUNCE_COOLDOWN_TICKS = 30;
    /**
     * Upward leap speed in blocks per tick, producing an approximately five-block apex at default physics settings.
     */
    private static final double POUNCE_VERTICAL_SPEED = 0.92;
    /**
     * Maximum physics ticks considered when solving a pounce's descending target-height crossing.
     */
    private static final int MAX_POUNCE_FLIGHT_TICKS = 60;
    /**
     * Delay between close-range melee attacks, in behavior ticks.
     */
    private static final int MELEE_COOLDOWN_TICKS = 20;
    /**
     * Grounded ticks spent preparing the initial close-range bite.
     */
    private static final int MELEE_PREPARATION_TICKS = 3;
    // Pounce impact and ordinary melee retain separate health-point values so balancing one attack cannot alter the other.
    /**
     * Damage from one confirmed airborne pounce contact, in health points.
     */
    private static final float POUNCE_DAMAGE = 1.0f;
    /**
     * Damage from one ordinary close-range bite, in health points.
     */
    private static final float MELEE_DAMAGE = 3.0f;
    /**
     * Grounded delay after landing before distance is evaluated again, in behavior ticks.
     */
    private static final int RECOVERY_TICKS = 6;
    /**
     * Ordinary approach speed in blocks per tick.
     */
    private static final float WALKING_SPEED = 0.16f;
    /**
     * Reduced approach speed while the fox displays its stalking pose.
     */
    private static final float STALKING_SPEED = 0.06f;

    /**
     * Retained prey ID whose movement last justified the current route.
     */
    private Long routeTargetId;
    /**
     * Reused route destination for bounded prey tracking.
     */
    private Vector3d routeTarget;
    /**
     * Current prey or food identity; a change resets preparation tied to the previous target.
     */
    private Long activeTargetId;
    /**
     * Prey captured at launch; sensor retargeting cannot redirect an airborne hit. Landing and cleanup release this
     * identity so later attacks use the sensor's current prey selection.
     */
    private Long pounceTargetId;
    /**
     * Reused look destination that follows the prey during movement.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Current hunting phase; only {@code AIRBORNE} retains flight ownership until landing.
     */
    private Phase phase = Phase.APPROACH;
    /**
     * Elapsed ticks in preparation, flight, landing, or recovery, according to {@code phase}.
     */
    private int phaseTicks;
    /**
     * Remaining pounce cooldown in behavior ticks.
     */
    private int pounceCooldownTicks;
    /**
     * Remaining close-range melee cooldown in behavior ticks.
     */
    private int meleeCooldownTicks;
    /**
     * Whether this pounce already attempted its single airborne bite.
     */
    private boolean pounceHit;

    /**
     * Initializes hunt-local state and installs the fox's ordinary approach speed. The executor does not alter
     * sensor-owned prey or food memories, so a valid target remains available after this behavior stops.
     */
    @Override
    public void onStart(EntityIntelligent fox) {
        routeTargetId = null;
        routeTarget = null;
        activeTargetId = null;
        pounceTargetId = null;
        phase = Phase.APPROACH;
        phaseTicks = 0;
        pounceCooldownTicks = 0;
        meleeCooldownTicks = 0;
        pounceHit = false;
        fox.setMovementSpeed(WALKING_SPEED);
        setFoxPose(fox, false, false);
    }

    /**
     * Executes one hunting or foraging phase for the sensor-selected entity and returns whether this behavior remains
     * active. Missing, dead, cross-dimension, or out-of-range targets outside flight clear stale memory and release
     * owned state.
     *
     * <p>
     * World-space box separation separates bite reach from close pursuit. A fox inside approach distance keeps routing
     * until its boxes reach bite distance, while more distant prey can be stalked or prepared for a pounce. Food uses
     * its own runtime-ID memory and pickup distance, and prey always takes precedence when both target memories exist.
     * Melee preparation and cooldown remain stable through small target movements instead of restarting each tick.
     *
     * <p>
     * During flight, physics owns velocity and route control even if the sensor clears or replaces its target memory.
     * The launch prey ID remains authoritative for one possible pounce hit; after landing, current target memories
     * select the next hunt action. A close bite uses wider bounding-box reach and its own timer, independent of pounce
     * damage, so a nearby survivor can be attacked after recovery.
     */
    @Override
    public boolean execute(EntityIntelligent fox) {
        if (pounceCooldownTicks > 0) {
            pounceCooldownTicks--;
        }
        if (meleeCooldownTicks > 0) {
            meleeCooldownTicks--;
        }
        if (phase == Phase.AIRBORNE) {
            return executeAirborne(fox);
        }
        if (phase == Phase.LANDING) {
            beginRecovery(fox);
            return true;
        }
        if (phase == Phase.RECOVERY) {
            phaseTicks++;
            setFoxPose(fox, false, false);
            clearRoute(fox);
            if (fox.isOnGround() && phaseTicks >= RECOVERY_TICKS) {
                phase = Phase.APPROACH;
                phaseTicks = 0;
            }
            return true;
        }

        var targetId = fox.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            return executeFood(fox);
        }
        var target = fox.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving livingTarget)
                || target.isDead()
                || target.getDimension() != fox.getDimension()
                || !FoxPreySensor.isWithinPreyRange(fox, target)) {
            fox.getMemoryStorage().clear(MemoryTypes.ATTACK_TARGET);
            clearState(fox);
            return false;
        }

        if (!Objects.equals(activeTargetId, targetId)) {
            resetForTargetChange(fox, targetId);
        }

        var targetLocation = target.getLocation();
        var foxLocation = fox.getLocation();
        double distanceSquared = foxLocation.distanceSquared(targetLocation);
        double boxDistanceSquared = boxDistanceSquared(fox.getOffsetAABB(), target.getOffsetAABB());
        updateLookTarget(fox, targetLocation, target.getEyeHeight());

        if (boxDistanceSquared <= MELEE_REACH_SQUARED) {
            executeMelee(fox, livingTarget, targetLocation);
            return true;
        }

        if (isMeleePhase(phase) && boxDistanceSquared <= MELEE_EXIT_REACH_SQUARED) {
            approachMeleeReach(fox, targetId, targetLocation);
            return true;
        }

        if (isMeleePhase(phase)) {
            phase = Phase.APPROACH;
            phaseTicks = 0;
            setFoxPose(fox, false, false);
        }

        if (boxDistanceSquared <= MELEE_APPROACH_REACH_SQUARED) {
            phase = Phase.MELEE_APPROACH;
            phaseTicks = 0;
            approachMeleeReach(fox, targetId, targetLocation);
            return true;
        }

        if (distanceSquared > POUNCE_DISTANCE_SQUARED) {
            phase = Phase.APPROACH;
            phaseTicks = 0;
            boolean stalking = distanceSquared <= STALK_APPROACH_DISTANCE_SQUARED;
            fox.setMovementSpeed(stalking ? STALKING_SPEED : WALKING_SPEED);
            setFoxPose(fox, stalking, false);
            updateRoute(fox, targetId, targetLocation);
            return true;
        }

        if (pounceCooldownTicks > 0) {
            phase = Phase.APPROACH;
            phaseTicks = 0;
            fox.setMovementSpeed(STALKING_SPEED);
            setFoxPose(fox, true, false);
            updateRoute(fox, targetId, targetLocation);
            return true;
        }

        fox.setMovementSpeed(STALKING_SPEED);
        clearRoute(fox);
        setFoxPose(fox, true, true);
        if (phase != Phase.PREPARING_POUNCE) {
            phase = Phase.PREPARING_POUNCE;
            phaseTicks = 0;
        }
        faceTarget(fox, targetLocation);
        phaseTicks++;
        if (fox.isOnGround() && phaseTicks >= STALK_DURATION_TICKS) {
            startPounce(fox, livingTarget, targetId, targetLocation);
        }
        return true;
    }

    /**
     * Holds exclusive flight ownership until physics reports landing, even when prey memory changes or disappears.
     *
     * <p>
     * The launch target ID prevents a later sensor scan from redirecting contact damage to another animal. Missing,
     * dead, or cross-dimension prey simply makes this pounce a miss; the Fox still keeps its interested pose and leaves
     * velocity untouched until ground contact. This keeps navigation from reclaiming movement during the ballistic arc.
     */
    private boolean executeAirborne(EntityIntelligent fox) {
        setFoxPose(fox, false, true);
        phaseTicks++;
        if (pounceTargetId != null) {
            var candidate = fox.getDimension().getEntityManager().getEntity(pounceTargetId);
            if (candidate instanceof EntityLiving target
                    && !candidate.isDead()
                    && candidate.getDimension() == fox.getDimension()) {
                var targetLocation = candidate.getLocation();
                updateLookTarget(fox, targetLocation, candidate.getEyeHeight());
                if (!pounceHit
                        && phaseTicks >= 2
                        && boxDistanceSquared(fox.getOffsetAABB(), candidate.getOffsetAABB())
                        <= POUNCE_HIT_REACH_SQUARED) {
                    pounceHit = true;
                    applyPounceDamage(fox, target);
                }
            }
        }
        if (fox.isOnGround()) {
            phase = Phase.LANDING;
            phaseTicks = 0;
        }
        return true;
    }

    /**
     * Routes toward valid dropped food or consumes one item when the Fox reaches pickup distance.
     *
     * <p>
     * The sensor stores only an item runtime ID, so the executor revalidates the live entity, dimension, stack count,
     * and food tag before acting. A stale or invalid item clears its memory and ends this behavior, allowing ambient
     * movement to resume rather than leaving the Fox on an obsolete item route.
     */
    private boolean executeFood(EntityIntelligent fox) {
        var memory = fox.getMemoryStorage();
        var foodTargetId = memory.get(MemoryTypes.FOX_FOOD_TARGET);
        if (foodTargetId == null) {
            clearState(fox);
            return false;
        }
        var candidate = fox.getDimension().getEntityManager().getEntity(foodTargetId);
        if (!(candidate instanceof EntityItem item)
                || item.isDead()
                || item.getDimension() != fox.getDimension()
                || !isFood(item)) {
            memory.clear(MemoryTypes.FOX_FOOD_TARGET);
            clearState(fox);
            return false;
        }

        if (!Objects.equals(activeTargetId, foodTargetId)) {
            resetForTargetChange(fox, foodTargetId);
        }

        var itemLocation = item.getLocation();
        updateLookTarget(fox, itemLocation, item.getEyeHeight());
        setFoxPose(fox, false, false);
        fox.setMovementSpeed(WALKING_SPEED);
        if (fox.getLocation().distanceSquared(itemLocation) <= FOOD_PICKUP_DISTANCE_SQUARED) {
            memory.clear(MemoryTypes.FOX_FOOD_TARGET);
            if (consumeFoodItem(fox, item)) {
                return false;
            }
            clearState(fox);
            return false;
        }
        updateRoute(fox, foodTargetId, itemLocation);
        return true;
    }

    /**
     * Clears route and preparation state when a different prey or food item becomes active.
     * The new target must not inherit a windup or one-hit latch from the previous entity, so this transition also
     * resets phase timing and pose before the caller applies movement appropriate to the new target. Clearing the
     * route before retaining the new identity prevents controllers from following an endpoint for the previous prey
     * or food while the caller publishes a destination for the selected entity.
     */
    private void resetForTargetChange(EntityIntelligent fox, long targetId) {
        clearRoute(fox);
        activeTargetId = targetId;
        phase = Phase.APPROACH;
        phaseTicks = 0;
        pounceHit = false;
        pounceTargetId = null;
        setFoxPose(fox, false, false);
    }

    /**
     * Releases the executor's route, look intent, and native Fox pose when another behavior interrupts the hunt. The
     * sensor-selected prey or food memory remains available unless this executor has resolved it as stale. If
     * interruption occurs during flight, the physics-owned landing protection remains armed until ground contact.
     */
    @Override
    public void onInterrupt(EntityIntelligent fox) {
        clearState(fox);
        fox.setMovementSpeed(WALKING_SPEED);
    }

    /**
     * Clears hunt-local state when hunting or foraging stops and restores ordinary approach speed. Scheduler stop
     * leaves a valid sensor-selected prey or food target available for its next refresh, but clears Fox pose memories.
     * An airborne pounce keeps its one-landing fall protection after scheduler cleanup.
     */
    @Override
    public void onStop(EntityIntelligent fox) {
        clearState(fox);
        routeTargetId = null;
        routeTarget = null;
        fox.setMovementSpeed(WALKING_SPEED);
    }

    /**
     * Updates the retained route when prey identity changes or its goal moves at least two blocks. Smaller prey
     * movements leave the current path intact so continuous target tracking does not trigger a route search every tick.
     */
    private void updateRoute(EntityIntelligent fox, long targetId, Location3dc location) {
        if (routeTarget == null || routeTargetId == null || routeTargetId != targetId
                || routeTarget.distanceSquared(location) >= 4) {
            if (routeTarget == null) {
                routeTarget = new Vector3d(location.x(), location.y(), location.z());
            } else {
                routeTarget.set(location.x(), location.y(), location.z());
            }
            routeTargetId = targetId;
            EntityControlHelper.setRouteTarget(fox, routeTarget);
        }
    }

    /**
     * Mutates the retained look vector toward prey's eyes so the look controller follows it without recalculating the
     * route. The vector remains owned by this executor until {@code clearState} releases it.
     */
    private void updateLookTarget(EntityIntelligent fox, Location3dc location, double eyeHeight) {
        lookTarget.set(location.x(), location.y() + eyeHeight, location.z());
        if (fox.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(fox, lookTarget);
        }
    }

    /**
     * Moves the fox toward bite reach while retaining an active melee cooldown or preparation phase. The slow close
     * pursuit keeps the stalking posture active, and the look controller tracks the head independently of body turning.
     */
    private void approachMeleeReach(EntityIntelligent fox, long targetId, Location3dc targetLocation) {
        fox.setMovementSpeed(STALKING_SPEED);
        setFoxPose(fox, true, false);
        faceTarget(fox, targetLocation);
        updateRoute(fox, targetId, targetLocation);
    }

    /**
     * Advances the grounded bite windup, then attempts one three-point melee hit and starts its independent cooldown.
     * If prey leaves attack reach but remains nearby, the caller retains this phase and resumes the route first.
     * The timer decreases once at the beginning of each executor tick, so a nearby survivor is bitten again when the
     * full interval expires. Target replacement resets phase timing rather than carrying an old windup into a new hunt.
     */
    private void executeMelee(EntityIntelligent fox, EntityLiving target, Location3dc targetLocation) {
        if (phase != Phase.MELEE_PREPARATION
                && phase != Phase.MELEE_ATTACK
                && phase != Phase.MELEE_COOLDOWN) {
            phase = Phase.MELEE_PREPARATION;
            phaseTicks = 0;
        }

        fox.setMovementSpeed(STALKING_SPEED);
        clearRoute(fox);
        faceTarget(fox, targetLocation);

        if (phase == Phase.MELEE_PREPARATION) {
            setFoxPose(fox, true, false);
            phaseTicks++;
            if (phaseTicks < MELEE_PREPARATION_TICKS) {
                return;
            }
            phase = Phase.MELEE_ATTACK;
        }

        if (phase == Phase.MELEE_COOLDOWN && meleeCooldownTicks > 0) {
            setFoxPose(fox, false, false);
            return;
        }

        phase = Phase.MELEE_ATTACK;
        if (meleeCooldownTicks == 0) {
            performMeleeAttack(fox, target);
            meleeCooldownTicks = MELEE_COOLDOWN_TICKS;
        }
        phase = Phase.MELEE_COOLDOWN;
        phaseTicks = 0;
        setFoxPose(fox, false, false);
    }

    /**
     * Turns the Fox body toward prey by at most twelve degrees per tick while preserving position and pitch. The look
     * controller independently smooths head yaw, so both model directions converge without a rotation snap.
     *
     * <p>
     * Only the target-relative difference is normalized; the applied step is added to the existing yaw without
     * normalization. Entity location and movement packets retain that continuous value, so a crossing from
     * {@code 179} to {@code 181} is encoded as two degrees rather than almost a full turn. This keeps pounce facing
     * consistent with the shared head-yaw controller.
     */
    private static void faceTarget(EntityIntelligent fox, Location3dc targetLocation) {
        var location = fox.getLocation();
        var direction = new Vector3d(targetLocation.x() - location.x(), 0, targetLocation.z() - location.z());
        if (direction.lengthSquared() < 1.0E-8) {
            return;
        }

        double difference = wrapYawDifference(MathUtils.getYawFromVector(direction) - location.yaw());
        double step = Math.max(-12.0, Math.min(12.0, difference));
        if (Math.abs(step) > 0.001) {
            // Avoid movement broadcasts for sub-millidegree yaw changes.
            fox.trySetLocation(new Location3d(
                    location.x(), location.y(), location.z(), location.pitch(),
                    location.yaw() + step, location.dimension()
            ));
        }
    }

    /**
     * Returns the squared shortest distance between two world-space collision boxes, using zero on overlapping axes.
     */
    private static double boxDistanceSquared(AABBdc first, AABBdc second) {
        double dx = intervalGap(first.minX(), first.maxX(), second.minX(), second.maxX());
        double dy = intervalGap(first.minY(), first.maxY(), second.minY(), second.maxY());
        double dz = intervalGap(first.minZ(), first.maxZ(), second.minZ(), second.maxZ());
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Returns the nonnegative separation between two closed coordinate intervals.
     */
    private static double intervalGap(double firstMin, double firstMax, double secondMin, double secondMax) {
        return Math.max(Math.max(firstMin - secondMax, secondMin - firstMax), 0);
    }

    /**
     * Returns whether the current phase holds melee approach, preparation, attack, or cooldown ownership.
     */
    private static boolean isMeleePhase(Phase phase) {
        return phase == Phase.MELEE_APPROACH
                || phase == Phase.MELEE_PREPARATION
                || phase == Phase.MELEE_ATTACK
                || phase == Phase.MELEE_COOLDOWN;
    }

    /**
     * Normalizes a yaw difference into the signed interval used to choose the shortest turn.
     */
    private static double wrapYawDifference(double angle) {
        double wrapped = angle % 360.0;
        if (wrapped >= 180.0) {
            wrapped -= 360.0;
        } else if (wrapped < -180.0) {
            wrapped += 360.0;
        }
        return wrapped;
    }

    /**
     * Starts one physics-driven leap toward the current prey and publishes the jump action only after motion is
     * accepted. The vertical speed uses the default gravity and air-retention recurrence; the horizontal speed is
     * calculated from the target's descending collision window and the launch block's friction. If that arc cannot
     * intersect the target's vertical span, the Fox keeps routing instead of launching a guaranteed miss. Interested
     * metadata remains active so the stock client controller enters pounce and the bundled bones follow vertical speed.
     * The prey runtime ID is captured only after accepted motion, and accepted launch arms one-landing fall protection.
     *
     * <p>
     * The motion setter remains cancellable by normal entity events. Accepted velocity replaces the walking vector,
     * and route control remains cleared so {@code WalkController} cannot steer against the jump. Rejection enters
     * recovery with a cooldown rather than retrying the same denied motion every tick.
     */
    private void startPounce(EntityIntelligent fox, EntityLiving target, long targetId, Location3dc targetLocation) {
        var pounceMotion = calculatePounceMotion(fox, target);
        if (pounceMotion == null) {
            phase = Phase.APPROACH;
            phaseTicks = 0;
            pounceCooldownTicks = POUNCE_COOLDOWN_TICKS;
            fox.setMovementSpeed(STALKING_SPEED);
            setFoxPose(fox, true, false);
            updateRoute(fox, targetId, targetLocation);
            return;
        }
        if (fox.setMotion(pounceMotion)) {
            setPounceFallProtection(fox, true);
            phase = Phase.AIRBORNE;
            phaseTicks = 0;
            pounceHit = false;
            pounceTargetId = targetId;
            setFoxPose(fox, false, true);
            fox.applyAction(SimpleEntityAction.JUMP);
        } else {
            phase = Phase.RECOVERY;
            phaseTicks = 0;
            pounceTargetId = null;
            pounceCooldownTicks = POUNCE_COOLDOWN_TICKS;
            setFoxPose(fox, false, false);
        }
    }

    /**
     * Calculates a launch vector that reaches the target's box during descent when it remains stationary.
     * The vertical recurrence follows {@code EntityPhysicsComponentImpl.updateMotion}, and the horizontal travel sum
     * includes the support-block friction update applied on the first physics tick after takeoff. This initial ground
     * loss is why a fixed horizontal speed falls short of prey near the outer pounce boundary.
     *
     * <p>
     * The target's world-space box determines the first descending tick where the Fox's vertical span can overlap it.
     * The returned vector aims its horizontal displacement at that tick, while actual collision checks still decide
     * whether moving prey or intervening terrain cause a miss. {@code null} means gravity, retention, or target height
     * provides no descending overlap within the bounded simulation horizon, so the caller resumes routing.
     */
    private static Vector3d calculatePounceMotion(EntityIntelligent fox, EntityLiving target) {
        var foxBox = fox.getOffsetAABB();
        var targetBox = target.getOffsetAABB();
        double foxHeight = foxBox.maxY() - foxBox.minY();
        double targetMinOffset = targetBox.minY() - foxBox.minY();
        double targetMaxOffset = targetBox.maxY() - foxBox.minY();
        double airRetention = 1.0 - fox.getDragFactorInAir();
        double gravity = fox.hasGravity() ? fox.getGravity() : 0.0;
        if (gravity <= 0.0 || airRetention <= 0.0 || airRetention > 1.0) {
            return null;
        }

        double verticalOffset = 0.0;
        double verticalSpeed = POUNCE_VERTICAL_SPEED;
        int contactTicks = -1;
        for (int tick = 1; tick <= MAX_POUNCE_FLIGHT_TICKS; tick++) {
            verticalOffset += verticalSpeed;
            verticalSpeed = (verticalSpeed - gravity) * airRetention;
            if (verticalSpeed < 0.0
                    && verticalOffset <= targetMaxOffset
                    && verticalOffset + foxHeight >= targetMinOffset) {
                contactTicks = tick;
                break;
            }
        }
        if (contactTicks < 0) {
            return null;
        }

        double groundRetention = fox.getBlockStateStandingOn().getBlockStateData().friction()
                * (1.0 - fox.getDragFactorOnGround());
        if (!Double.isFinite(groundRetention) || groundRetention < 0.0 || groundRetention > 1.0) {
            return null;
        }
        double horizontalTravelFactor = 1.0;
        double retainedHorizontalSpeed = groundRetention;
        for (int tick = 1; tick < contactTicks; tick++) {
            horizontalTravelFactor += retainedHorizontalSpeed;
            retainedHorizontalSpeed *= airRetention;
        }

        double foxCenterX = (foxBox.minX() + foxBox.maxX()) * 0.5;
        double foxCenterZ = (foxBox.minZ() + foxBox.maxZ()) * 0.5;
        double targetCenterX = (targetBox.minX() + targetBox.maxX()) * 0.5;
        double targetCenterZ = (targetBox.minZ() + targetBox.maxZ()) * 0.5;
        double dx = targetCenterX - foxCenterX;
        double dz = targetCenterZ - foxCenterZ;
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        if (horizontalDistance < 1.0E-6) {
            return new Vector3d(0.0, POUNCE_VERTICAL_SPEED, 0.0);
        }

        double horizontalSpeed = horizontalDistance / horizontalTravelFactor;
        return new Vector3d(
                dx / horizontalDistance * horizontalSpeed,
                POUNCE_VERTICAL_SPEED,
                dz / horizontalDistance * horizontalSpeed
        );
    }

    /**
     * Begins recovery after the landing state has been observed on a later AI tick.
     * It also clears any unconsumed launch protection, covering blocked takeoffs that remained grounded.
     */
    private void beginRecovery(EntityIntelligent fox) {
        setPounceFallProtection(fox, false);
        phase = Phase.RECOVERY;
        phaseTicks = 0;
        pounceTargetId = null;
        pounceCooldownTicks = POUNCE_COOLDOWN_TICKS;
        setFoxPose(fox, false, false);
        clearRoute(fox);
    }

    /**
     * Applies one point of damage for a confirmed pounce contact without changing melee cooldown state.
     *
     * <p>
     * The airborne caller sets the leap's one-hit latch before invoking this method, so event callbacks cannot repeat
     * impact damage during the same flight. Melee has an independent cooldown and can start after landing recovery;
     * the separate phase transition prevents one contact from triggering both attack paths. Bite feedback plays only
     * when the target accepts pounce damage.
     */
    private void applyPounceDamage(EntityIntelligent fox, EntityLiving target) {
        var damage = DamageContainer.entityAttack(fox, POUNCE_DAMAGE);
        damage.setCriticalEligible(false);
        if (target.attack(damage)) {
            fox.getDimension().addSound(fox.getLocation(), new CustomSound(SoundNames.MOB_FOX_BITE));
        }
    }

    /**
     * Applies the established three-point melee damage and emits bite feedback only when accepted. A successful bite
     * may consume nearby food, while the independent foraging path can seek food without requiring an attack.
     */
    private void performMeleeAttack(EntityIntelligent fox, EntityLiving target) {
        if (target.attack(DamageContainer.entityAttack(fox, MELEE_DAMAGE))) {
            fox.applyAction(SimpleEntityAction.SWING_ARM);
            fox.getDimension().addSound(fox.getLocation(), new CustomSound(SoundNames.MOB_FOX_BITE));
            pickUpAndEatFood(fox);
        }
    }

    /**
     * Eats one nearby dropped food item after an accepted hunt hit and leaves unrelated stacks untouched. The entity
     * manager supplies live item entities in the fox's dimension; empty or non-food stacks are rejected before use.
     *
     * <p>
     * A stack with multiple items loses exactly one count and its entity broadcasts the new state. A one-item stack
     * clears the carried reference before removal, preventing the same item from remaining available to later pickup
     * or persistence handling. The helper also emits the Fox's eat action and sound only after a stack update succeeds.
     */
    private static void pickUpAndEatFood(EntityIntelligent fox) {
        for (var candidate : fox.getDimension().getEntityManager().getEntities().values()) {
            if (!(candidate instanceof EntityItem itemEntity)
                    || itemEntity.isDead()
                    || itemEntity.getDimension() != fox.getDimension()
                    || fox.getLocation().distanceSquared(candidate.getLocation()) > 2.25) {
                continue;
            }
            if (consumeFoodItem(fox, itemEntity)) {
                return;
            }
        }
    }

    /**
     * Consumes exactly one valid food unit and updates or removes its owning dropped-item entity.
     *
     * <p>
     * Multi-item stacks retain their remaining count and publish the changed state. A one-item stack clears the
     * entity's carried reference before removal, preventing the consumed item from being picked up or saved again.
     * Invalid or empty stacks return {@code false} without changing the item entity, letting callers clear stale
     * target memory instead of reporting a successful consumption. Callers validate entity liveness, dimension, and
     * pickup distance before invoking this mutation, so the stack update cannot consume a distant or foreign drop.
     */
    private static boolean consumeFoodItem(EntityIntelligent fox, EntityItem itemEntity) {
        var stack = itemEntity.getItemStack();
        if (stack == null
                || stack.getCount() <= 0
                || !stack.getItemType().hasItemTag(ItemTags.IS_FOOD)) {
            return false;
        }
        if (stack.getCount() == 1) {
            itemEntity.setItemStack(null);
            itemEntity.remove();
        } else {
            stack.setCount(stack.getCount() - 1);
            itemEntity.broadcastState();
        }
        fox.applyAction(SimpleEntityAction.EAT);
        fox.getDimension().addSound(fox.getLocation(), new CustomSound(SoundNames.MOB_FOX_EAT));
        return true;
    }

    /**
     * Returns whether a dropped item currently contains a positive food-tagged stack.
     */
    private static boolean isFood(EntityItem itemEntity) {
        var stack = itemEntity.getItemStack();
        return stack != null
                && stack.getCount() > 0
                && stack.getItemType().hasItemTag(ItemTags.IS_FOOD);
    }

    /**
     * Clears the retained route target and movement segment together.
     */
    private void clearRoute(EntityIntelligent fox) {
        EntityControlHelper.removeRouteTarget(fox);
        routeTargetId = null;
        routeTarget = null;
    }

    /**
     * Releases route, native stalking/interested metadata, and this executor's look vector while preserving valid
     * sensor-owned prey or food memories. The look target is removed only when this executor still owns its exact
     * vector. Protection remains armed when this cleanup interrupts an airborne arc and is released by physics at
     * landing; grounded cleanup clears it immediately.
     */
    private void clearState(EntityIntelligent fox) {
        clearRoute(fox);
        if (phase != Phase.AIRBORNE) {
            setPounceFallProtection(fox, false);
        }
        setFoxPose(fox, false, false);
        if (fox.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(fox);
        }
        phase = Phase.APPROACH;
        phaseTicks = 0;
        pounceCooldownTicks = 0;
        meleeCooldownTicks = 0;
        pounceHit = false;
        pounceTargetId = null;
        activeTargetId = null;
    }

    /**
     * Updates the registered Fox's one-shot landing protection.
     * A Fox missing its specialized physics component fails explicitly instead of silently retaining ordinary pounce
     * fall damage; non-Fox test or extension entities do not require Fox-specific landing state.
     */
    private static void setPounceFallProtection(EntityIntelligent fox, boolean enabled) {
        var entityType = fox.getEntityType();
        if (entityType == null || entityType != EntityTypes.FOX) {
            return;
        }
        if (!(fox instanceof ComponentClass componentClass)) {
            throw new IllegalStateException("Registered Fox entities must use component-backed server implementations");
        }
        var physics = componentClass.getComponent(FoxPouncePhysicsComponentImpl.class);
        if (physics == null) {
            throw new IllegalStateException("Registered Fox entities must use pounce-aware physics");
        }
        if (enabled) {
            physics.beginPounce();
        } else {
            physics.clearPounceFallProtection();
        }
    }

    /**
     * Changes stalking and interested memories together, queuing one metadata publication only when either pose
     * changes. Bedrock uses stalking for crouch and interested for pounce preparation; melee preparation stays
     * uninterested so the pounce-only head tilt is not activated. The airborne animation follows actual vertical speed.
     */
    private void setFoxPose(EntityIntelligent fox, boolean stalking, boolean interested) {
        var memory = fox.getMemoryStorage();
        boolean currentStalking = Boolean.TRUE.equals(memory.get(MemoryTypes.FOX_STALKING));
        boolean currentInterested = Boolean.TRUE.equals(memory.get(MemoryTypes.FOX_INTERESTED));
        if (currentStalking == stalking && currentInterested == interested) {
            return;
        }
        memory.put(MemoryTypes.FOX_STALKING, stalking);
        memory.put(MemoryTypes.FOX_INTERESTED, interested);
        fox.getBehaviorGroup().addSyncedAction(fox::broadcastState);
    }
}
