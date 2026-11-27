package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3d;

/**
 * {@code SpatialController} applies bounded 3D steering to aquatic and flying
 * entities. It consumes the next route endpoint, ramps acceleration, and keeps
 * orientation separate from motion so the existing look controller can smooth
 * head and body direction without changing route geometry.
 */
public class SpatialController implements Controller {

    /**
     * Maximum speed increase in blocks per tick.
     */
    private final double acceleration;
    /**
     * Maximum commanded horizontal speed.
     */
    private final double speed;
    /**
     * Reused motion proposal to avoid per-tick vector allocation.
     */
    private final Vector3d proposedMotion = new Vector3d();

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
     * Moves toward the current 3D endpoint with bounded acceleration and reports
     * whether the motion setter was invoked. Arrivals produce a zero proposal,
     * and external impulses above the current route speed remain capped rather
     * than repeatedly replaced.
     *
     * @param entity aquatic or flying entity receiving the motion proposal
     * @return whether a motion proposal was accepted or reached its stop state
     */
    @Override
    public boolean control(EntityIntelligent entity) {
        var end = entity.getMoveDirectionEnd();
        if (end == null) {
            proposedMotion.set(0, 0, 0);
            return entity.setMotion(proposedMotion);
        }
        var location = entity.getLocation();
        proposedMotion.set(end.x() - location.x(), end.y() - location.y(), end.z() - location.z());
        double length = proposedMotion.length();
        if (length < 0.55) {
            proposedMotion.set(0, 0, 0);
            return entity.setMotion(proposedMotion);
        }
        proposedMotion.mul(Math.min(speed, length) / length);
        var current = entity.getMotion();
        if (current != null) {
            proposedMotion.x = approach(current.x(), proposedMotion.x, acceleration);
            proposedMotion.y = approach(current.y(), proposedMotion.y, acceleration);
            proposedMotion.z = approach(current.z(), proposedMotion.z, acceleration);
        }
        return entity.setMotion(proposedMotion);
    }

    /**
     * Moves a velocity component toward its requested value without exceeding
     * the configured acceleration increment.
     */
    private static double approach(double current, double target, double acceleration) {
        if (target > current) {
            return Math.min(target, current + acceleration);
        }
        return Math.max(target, current - acceleration);
    }
}
