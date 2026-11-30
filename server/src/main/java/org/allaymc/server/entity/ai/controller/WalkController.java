package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3dc;
import org.joml.primitives.AABBd;

/**
 * {@code WalkController} prepares horizontal walking requests along the current
 * movement segment and adds jump requests when ground obstacles require them.
 * It preserves substantial external impulses, yields to sourced knockback, and
 * can limit acceleration and turning for entities that need gradual pursuit.
 *
 * <p>
 * Each call derives motion from the current waypoint, caps speed by remaining
 * horizontal distance, and applies optional speed and heading limits before
 * submitting the delta through the entity motion event. A bounded turn keeps
 * movement direction aligned with body rotation without injecting random
 * offsets. The default constructor retains immediate steering; configured
 * instances can ramp up and turn gradually without changing route semantics.
 *
 * <p>
 * The behavior group advances waypoints before controllers run and supplies a
 * fresh route when a target changes or navigation stops making progress.
 * Progress is measured against the current endpoint, and an unchanged best
 * distance for the configured interval requests route recalculation rather
 * than repeatedly steering into an obstruction. Repeated recovery requests
 * back off for the same target, while target replacement or actual progress
 * restores the shorter timeout. The controller does not calculate paths
 * itself. Jump eligibility combines cooldown, ground contact, waypoint height,
 * projected collision, and a feet-level collision check; an active {@code JUMP}
 * claim suppresses this controller-owned impulse so a behavior can own a
 * species-specific leap. Sourced knockback suspends steering while ordinary
 * sunlight fire damage does not. Upward sourced knockback holds steering until ground contact and non-positive
 * vertical motion, preventing the controller from truncating the physics arc; horizontal-only hits keep the
 * bounded tick hold.
 *
 * @author daoge_cmd
 */
public class WalkController implements Controller {

    /**
     * {@code JUMP_COOL_DOWN} sets the minimum control-tick spacing between jump
     * impulses, preventing an eligible grounded entity from jumping again on
     * every tick.
     */
    protected static final int JUMP_COOL_DOWN = 10;
    /**
     * {@code DAMAGE_MOVEMENT_HOLD_TICKS} gives the physics pipeline ten entity ticks before route steering resumes.
     */
    protected static final int DAMAGE_MOVEMENT_HOLD_TICKS = 10;
    // These limits distinguish external impulses and bound stalled-route retries, avoiding repeated searches while
    // keeping recovery responsive after a new target or genuine movement progress.
    /**
     * Ratio above commanded walking speed that identifies an external impulse.
     */
    protected static final double LARGE_IMPULSE_SPEED_MULTIPLIER = 1.5;
    /**
     * Control-call count without progress before requesting a fresh route.
     */
    protected static final int ROUTE_STUCK_TICKS = 40;
    /**
     * Maximum doubling level for repeated stalled-route recovery delays.
     */
    protected static final int ROUTE_STUCK_MAX_BACKOFF_LEVEL = 2;
    /**
     * Minimum squared-distance improvement counted as waypoint progress.
     */
    protected static final double ROUTE_PROGRESS_EPSILON_SQUARED = 0.01;

    /**
     * {@code currentJumpCoolDown} counts control calls since the last jump. Its
     * initial value permits an immediate jump, and every control call advances
     * it before direction checks.
     */
    protected int currentJumpCoolDown = JUMP_COOL_DOWN;
    /**
     * Last damage timestamp observed by this controller.
     */
    protected long observedDamageTime = -1;
    /**
     * Fallback inclusive entity tick for sourced knockback; upward impulses extend suspension through ground contact.
     */
    protected long damageMovementHoldEndTick = -1;
    /**
     * Whether sourced upward knockback has started a movement hold that ends on ground contact.
     */
    protected boolean knockbackLandingHold;
    /**
     * Maximum horizontal speed increase in blocks per tick per control call,
     * or positive infinity for the immediate-steering constructor.
     */
    protected final double maxHorizontalAcceleration;
    /**
     * Maximum horizontal heading change per control call, in radians.
     */
    protected final double maxHorizontalTurnRadians;
    /**
     * Current commanded horizontal speed in blocks per tick, retained between calls.
     */
    protected double controlledHorizontalSpeed;
    /**
     * Current horizontal movement heading in radians retained between calls.
     */
    protected double movementHeadingRadians;
    /**
     * Whether {@code movementHeadingRadians} has been initialized.
     */
    protected boolean hasMovementHeading;
    /**
     * Endpoint whose progress is currently being measured.
     */
    protected Vector3dc progressEnd;
    /**
     * Best squared horizontal distance recorded for {@code progressEnd}.
     */
    protected double bestProgressDistanceSquared;
    /**
     * Control calls without meaningful progress toward the current endpoint.
     */
    protected int ticksWithoutProgress;
    /**
     * Move-target reference associated with the current stalled-route history.
     */
    protected Vector3dc stalledTarget;
    /**
     * Consecutive stalled-route refreshes for {@code stalledTarget}.
     */
    protected int stalledRouteFailures;

    /**
     * Creates a controller that applies route velocity without acceleration or
     * turn limits, preserving the original behavior for existing registrations.
     */
    public WalkController() {
        this.maxHorizontalAcceleration = Double.POSITIVE_INFINITY;
        this.maxHorizontalTurnRadians = Math.PI;
    }

    /**
     * Creates a controller with bounded horizontal acceleration and heading
     * changes. Acceleration is measured in blocks per tick per control call;
     * the heading limit is measured in degrees per call.
     *
     * @param maxHorizontalAcceleration maximum speed increase in blocks per tick per control call
     * @param maxHeadingTurnDegrees maximum heading change in degrees per control call
     * @throws IllegalArgumentException if acceleration is not positive and finite or the turn limit is outside 1
     *                                  through 180 degrees
     */
    public WalkController(double maxHorizontalAcceleration, int maxHeadingTurnDegrees) {
        if (!Double.isFinite(maxHorizontalAcceleration) || maxHorizontalAcceleration <= 0) {
            throw new IllegalArgumentException("maxHorizontalAcceleration must be positive and finite");
        }
        if (maxHeadingTurnDegrees < 1 || maxHeadingTurnDegrees > 180) {
            throw new IllegalArgumentException("maxHeadingTurnDegrees must be between 1 and 180");
        }
        this.maxHorizontalAcceleration = maxHorizontalAcceleration;
        this.maxHorizontalTurnRadians = Math.toRadians(maxHeadingTurnDegrees);
    }

    /**
     * Requests movement toward the active endpoint, or preserves motion when
     * recovery, missing navigation, or a substantial external impulse requires
     * the controller to yield. Configured instances ramp horizontal speed and
     * rotate their movement heading by bounded amounts; the default instance
     * retains direct steering.
     *
     * <p>
     * A newly observed damage timestamp suspends requests only when the damage
     * has an entity or explicit knockback source. Fire ticks have neither source.
     * Upward sourced knockback remains protected until the entity is grounded
     * with non-positive vertical motion; horizontal-only hits use the fixed
     * tick hold. After either condition, only horizontal motion substantially
     * above walking speed remains protected; ordinary commanded walking
     * velocity must still be corrected each tick or friction creates
     * alternating steering gaps.
     *
     * <p>
     * Progress is tracked only while a usable segment remains. Forty calls
     * without a meaningful reduction in endpoint distance request a route
     * refresh through the behavior group; this controller never invokes the
     * pathfinder. Jump selection still requires ground contact and elapsed
     * cooldown, and a jump request supplements rather than replaces vertical
     * motion. An active {@code JUMP} claim suppresses obstacle jumping while
     * leaving horizontal steering intact. The return value reports whether
     * {@code addMotion} was requested, not whether an event accepted it.
     */
    @Override
    public boolean control(EntityIntelligent entity) {
        currentJumpCoolDown++;

        long lastDamageTime = entity.getLastDamageTime();
        if (lastDamageTime > observedDamageTime) {
            observedDamageTime = lastDamageTime;
            var lastDamage = entity.getLastDamage();
            // Only pause route steering for damage that can drive physics knockback; periodic fire ticks have neither source.
            if (lastDamage != null &&
                lastDamage.isHasKnockback() &&
                (lastDamage.getKnockbackSource() != null || lastDamage.getAttacker() instanceof Entity)) {
                damageMovementHoldEndTick = lastDamageTime + DAMAGE_MOVEMENT_HOLD_TICKS;
                if (lastDamage.getKnockbackVertical() > 0) {
                    knockbackLandingHold = true;
                }
            }
        }
        // Let sourced upward knockback complete its physics arc; the tick hold remains the fallback for horizontal-only impulses.
        if (knockbackLandingHold) {
            var verticalMotion = entity.getMotion().y();
            if (!entity.isOnGround() || verticalMotion > 0) {
                return false;
            }
            knockbackLandingHold = false;
            damageMovementHoldEndTick = entity.getTick() - 1;
        }
        if (entity.getTick() <= damageMovementHoldEndTick) {
            return false;
        }

        if (!entity.hasMoveDirection()) {
            resetMovementState(entity);
            return false;
        }

        var end = entity.getMoveDirectionEnd();
        if (end == null) {
            resetMovementState(entity);
            return false;
        }

        var loc = entity.getLocation();
        float speed = entity.getMovementSpeed();

        var motion = entity.getMotion();
        double horizontalMotionSquared = motion.x() * motion.x() + motion.z() * motion.z();
        double largeImpulseSpeed = speed * LARGE_IMPULSE_SPEED_MULTIPLIER;
        if (horizontalMotionSquared > largeImpulseSpeed * largeImpulseSpeed) {
            return false;
        }

        double dx = end.x() - loc.x();
        double dz = end.z() - loc.z();
        double horizontalDistSq = dx * dx + dz * dz;
        double horizontalDist = Math.sqrt(horizontalDistSq);

        // Skip negligible segments before normalization; the behavior group owns waypoint advancement.
        if (horizontalDist < 0.01) {
            progressEnd = null;
            ticksWithoutProgress = 0;
            return false;
        }

        updateNavigationProgress(entity, end, horizontalDistSq);

        double effectiveSpeed = Math.min(speed, horizontalDist);
        double factor = effectiveSpeed / horizontalDist;
        double targetMx = dx * factor;
        double targetMz = dz * factor;
        double desiredHeading = Math.atan2(targetMz, targetMx);
        double commandedSpeed = effectiveSpeed;

        if (Double.isFinite(maxHorizontalAcceleration)) {
            if (controlledHorizontalSpeed < effectiveSpeed) {
                controlledHorizontalSpeed = Math.min(
                        effectiveSpeed, controlledHorizontalSpeed + maxHorizontalAcceleration
                );
            } else {
                controlledHorizontalSpeed = Math.max(
                        effectiveSpeed, controlledHorizontalSpeed - maxHorizontalAcceleration
                );
            }
            commandedSpeed = Math.min(effectiveSpeed, controlledHorizontalSpeed);

            if (!hasMovementHeading) {
                // Bedrock yaw zero faces positive Z, so convert it to the controller's mathematical X/Z heading.
                movementHeadingRadians = Math.toRadians(90.0 + loc.yaw());
                hasMovementHeading = true;
            }
            double headingDifference = wrapRadians(desiredHeading - movementHeadingRadians);
            movementHeadingRadians += Math.max(
                    -maxHorizontalTurnRadians, Math.min(maxHorizontalTurnRadians, headingDifference)
            );
            targetMx = Math.cos(movementHeadingRadians) * commandedSpeed;
            targetMz = Math.sin(movementHeadingRadians) * commandedSpeed;
        } else {
            controlledHorizontalSpeed = effectiveSpeed;
        }

        // Ground contact and cooldown gate all jump causes. The waypoint and
        // collision tests cover raised nodes, blocked approaches, and feet trapped
        // inside a collision shape without adding another impulse on every tick.
        double motionY = 0;
        if (entity.isOnGround()
                && currentJumpCoolDown >= JUMP_COOL_DOWN
                && !entity.getBehaviorGroup().hasActiveControlClaim(BehaviorControl.JUMP)) {
            double dy = end.y() - loc.y();
            double entityWidth = entity.getAABB().maxX() - entity.getAABB().minX();
            // The squared-distance floor includes diagonal route neighbors, whose centers
            // can be farther apart horizontally than neighboring cardinal block centers.
            boolean shouldJump = dy > entity.getStepHeight()
                    && horizontalDistSq < Math.max(2.25, entityWidth);

            if (!shouldJump) {
                shouldJump = dy > 0 && collidesBlocks(entity, targetMx, targetMz);
            }

            if (!shouldJump) {
                int blockX = (int) Math.floor(loc.x());
                int blockY = (int) Math.floor(loc.y());
                int blockZ = (int) Math.floor(loc.z());
                var blockState = entity.getDimension().getBlockState(blockX, blockY, blockZ);
                var blockStateData = blockState.getBlockStateData();
                if (blockStateData.hasCollision()) {
                    shouldJump = loc.y() < blockStateData.collisionShape().unionAABB().maxY() + blockY;
                }
            }

            if (shouldJump) {
                // This upward impulse supplements current vertical motion for obstacle clearance.
                motionY = 0.55;
                currentJumpCoolDown = 0;
            }
        }
        entity.addMotion(targetMx - motion.x(), motionY, targetMz - motion.z());

        return true;
    }

    /**
     * Requests a fresh route when the active endpoint has not become closer.
     * Endpoint identity starts a new measurement, and only a meaningful
     * reduction replaces the best distance. Small corrections remain part of
     * the same measurement so collision jitter cannot postpone recovery
     * forever. Repeated failures for one move-target reference double the
     * timeout up to the configured cap; target replacement or genuine progress
     * clears that history. The behavior group invalidates the segment and
     * rejects asynchronous results captured for the superseded path.
     */
    protected void updateNavigationProgress(EntityIntelligent entity, Vector3dc end, double distanceSquared) {
        var moveTarget = entity.getMoveTarget();
        if (stalledTarget != moveTarget) {
            stalledTarget = moveTarget;
            stalledRouteFailures = 0;
        }

        if (progressEnd != end) {
            progressEnd = end;
            bestProgressDistanceSquared = distanceSquared;
            ticksWithoutProgress = 0;
            return;
        }

        if (bestProgressDistanceSquared - distanceSquared >= ROUTE_PROGRESS_EPSILON_SQUARED) {
            bestProgressDistanceSquared = distanceSquared;
            ticksWithoutProgress = 0;
            stalledRouteFailures = 0;
            return;
        }

        ticksWithoutProgress++;
        int backoffLevel = Math.min(stalledRouteFailures, ROUTE_STUCK_MAX_BACKOFF_LEVEL);
        int stuckTimeout = ROUTE_STUCK_TICKS << backoffLevel;
        if (ticksWithoutProgress >= stuckTimeout) {
            entity.getBehaviorGroup().setRouteUpdateRequired(true);
            progressEnd = null;
            ticksWithoutProgress = 0;
            stalledRouteFailures = Math.min(
                    stalledRouteFailures + 1, ROUTE_STUCK_MAX_BACKOFF_LEVEL
            );
        }
    }

    /**
     * Clears transient steering state while preserving retry history for the same target across asynchronous route gaps.
     * A changed or cleared target resets that history so a new pursuit does not inherit failures from an older decision.
     * Movement speed, heading, waypoint identity, and elapsed no-progress calls reset whenever directions disappear.
     * Retry count remains attached to the target reference across a pending search, preventing route gaps from
     * restarting retries immediately.
     */
    private void resetMovementState(EntityIntelligent entity) {
        controlledHorizontalSpeed = 0;
        hasMovementHeading = false;
        progressEnd = null;
        ticksWithoutProgress = 0;
        var moveTarget = entity.getMoveTarget();
        if (stalledTarget != moveTarget) {
            stalledTarget = moveTarget;
            stalledRouteFailures = 0;
        }
    }

    /**
     * Wraps an angle difference into the half-open interval from negative pi to positive pi.
     */
    private static double wrapRadians(double radians) {
        double wrapped = radians % (Math.PI * 2);
        if (wrapped >= Math.PI) {
            wrapped -= Math.PI * 2;
        } else if (wrapped < -Math.PI) {
            wrapped += Math.PI * 2;
        }
        return wrapped;
    }

    /**
     * Returns whether the horizontally translated entity bounds intersect any
     * block collision shape.
     */
    protected boolean collidesBlocks(EntityIntelligent entity, double dx, double dz) {
        var aabb = new AABBd(entity.getOffsetAABB()).translate(dx, 0, dz);
        return entity.getDimension().getCollidingBlockStates(aabb) != null;
    }
}
