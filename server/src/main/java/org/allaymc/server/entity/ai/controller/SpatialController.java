package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3d;

/**
 * {@code SpatialController} applies bounded three-dimensional steering to
 * aquatic and flying entities by consuming route endpoints and limiting each
 * velocity change. It leaves collision and motion integration to shared
 * systems while enabling gradual acceleration, braking, and route-free coasting.
 *
 * <p>
 * Route distance limits desired speed using a braking-distance calculation,
 * while missing or reached endpoints request a gradual stop rather than an
 * instantaneous zero velocity. This leaves an entity able to coast when its
 * route is interrupted and to hover once drag removes residual motion.
 * Sourced knockback suspends route correction for ten entity ticks so steering
 * cannot truncate the initial impulse. The inherited physics component still
 * resolves block collisions and applies ordinary air drag during that interval;
 * after it expires, the acceleration bound resumes steering without discarding
 * any remaining external velocity.
 */
public class SpatialController implements Controller {

    /**
     * Maximum speed increase in blocks per tick.
     */
    private final double acceleration;
    /**
     * Maximum commanded three-dimensional speed.
     */
    private final double speed;
    /**
     * Reused motion proposal to avoid per-tick vector allocation.
     */
    private final Vector3d proposedMotion = new Vector3d();
    /**
     * Last damage timestamp already observed when deciding whether route steering must yield.
     */
    private long observedDamageTime = -1;
    /**
     * Inclusive entity tick through which sourced knockback retains movement control.
     */
    private long damageMovementHoldEndTick = -1;

    /**
     * Creates a spatial controller with bounded acceleration and speed.
     *
     * @param acceleration maximum 3D velocity increase per control call
     * @param speed maximum absolute movement speed in blocks per tick
     * @throws IllegalArgumentException if either limit is not positive and finite
     */
    public SpatialController(double acceleration, double speed) {
        if (!Double.isFinite(acceleration) || acceleration <= 0
                || !Double.isFinite(speed) || speed <= 0) {
            throw new IllegalArgumentException("Spatial acceleration and speed must be positive and finite");
        }
        this.acceleration = acceleration;
        this.speed = speed;
    }

    /**
     * Moves toward the current 3D endpoint with a bounded acceleration and
     * speed, or gradually brakes when no endpoint remains. Desired speed falls
     * with the square root of the remaining distance so the entity can stop
     * near its waypoint instead of overshooting at cruise speed.
     *
     * <p>
     * A newly observed damage event suspends steering only when its source can
     * produce knockback. The motion proposal remains subject to the ordinary
     * cancellable setter, and its result reports that setter's acceptance.
     *
     * @param entity aquatic or flying entity receiving the motion proposal
     * @return whether the entity accepted the motion proposal
     */
    @Override
    public boolean control(EntityIntelligent entity) {
        observeKnockback(entity);
        if (entity.getTick() <= damageMovementHoldEndTick) {
            return false;
        }

        var current = entity.getMotion();
        var end = entity.getMoveDirectionEnd();
        if (end == null) {
            proposedMotion.set(0, 0, 0);
        } else {
            var location = entity.getLocation();
            proposedMotion.set(end.x() - location.x(), end.y() - location.y(), end.z() - location.z());
            double distance = proposedMotion.length();
            if (distance <= 0.25) {
                proposedMotion.set(0, 0, 0);
            } else {
                double brakingSpeed = Math.sqrt(2 * acceleration * (distance - 0.25));
                proposedMotion.mul(Math.min(speed, brakingSpeed) / distance);
            }
        }

        if (current != null) {
            proposedMotion.sub(current);
            double change = proposedMotion.length();
            if (change > acceleration) {
                proposedMotion.mul(acceleration / change);
            }
            proposedMotion.add(current);
        }
        return entity.setMotion(proposedMotion);
    }

    /**
     * Records the latest damage event and suspends route correction when its
     * attacker or explicit source can produce knockback. The hold end is based
     * on the entity tick value carried by the damage timestamp, matching the
     * existing walking controller's movement-yield convention.
     *
     * <p>
     * The timestamp is retained even when the event is not sourced, preventing
     * repeated inspection of the same damage during later control calls. Fire
     * damage without an entity or explicit source therefore leaves ordinary
     * flight steering active.
     */
    private void observeKnockback(EntityIntelligent entity) {
        long lastDamageTime = entity.getLastDamageTime();
        if (lastDamageTime <= observedDamageTime) {
            return;
        }

        observedDamageTime = lastDamageTime;
        var damage = entity.getLastDamage();
        if (damage != null && damage.isHasKnockback()
                && (damage.getKnockbackSource() != null || damage.getAttacker() instanceof Entity)) {
            damageMovementHoldEndTick = lastDamageTime + 10;
        }
    }
}
