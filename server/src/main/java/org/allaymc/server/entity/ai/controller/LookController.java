package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;

/**
 * {@code LookController} derives body yaw, head yaw, and pitch from route and look-target memories.
 * Route following uses a configurable body-turn bound, while target following can keep pitch horizontal and uses
 * the independent head-yaw component when present.
 *
 * <p>
 * Route-derived body yaw follows the next movement segment with a caller-selected per-tick turn bound. Existing callers
 * retain direct route alignment by using the default bound; passive-animal registrations select a smaller step. A look
 * target changes head yaw without turning the body, and the controller limits head offset from body yaw before moving
 * toward it by a bounded amount per control tick.
 * When target following has no target, the head eases back toward the current body direction; entities without the
 * head-yaw component retain their existing independent-rotation limitation.
 *
 * <p>
 * Target pitch is measured from the entity's eye position when enabled, while route pitch is available only when
 * target following is disabled. Callers can disable target pitch when looking should turn only the head horizontally;
 * those entities end with zero body pitch. The controller requests a location update only when body
 * yaw, pitch, or head yaw changes, allowing the existing move broadcast to synchronize changed head rotation without
 * emitting redundant movement packets for unchanged orientation.
 *
 * @author daoge_cmd
 */
public class LookController implements Controller {

    /**
     * {@code DEFAULT_BODY_YAW_STEP_DEGREES} preserves immediate route alignment for existing callers.
     * {@code MAX_HEAD_YAW_STEP_DEGREES} and {@code MAX_HEAD_YAW_OFFSET_DEGREES} bound head motion and its offset,
     * preventing idle targets from snapping or forcing a full backward head turn.
     */
    private static final int DEFAULT_BODY_YAW_STEP_DEGREES = 180;
    private static final double MAX_HEAD_YAW_STEP_DEGREES = 12.0;
    private static final double MAX_HEAD_YAW_OFFSET_DEGREES = 75.0;
    private static final double ROTATION_EPSILON = 0.001; // minimum encoded orientation change in degrees

    /**
     * Target-based head orientation flag.
     */
    protected final boolean lookAtTarget;
    /**
     * Route-based body orientation flag.
     */
    protected final boolean lookAtRoute;

    /**
     * Whether target elevation may change the entity's body pitch.
     */
    private final boolean lookAtTargetPitch;

    /**
     * {@code maxBodyYawStepDegrees} sets the maximum route-driven body turn per control tick.
     */
    private final int maxBodyYawStepDegrees;

    /**
     * Creates a controller with the supplied target and route orientation flags.
     * The default step preserves direct route alignment for existing callers that do not request gradual body turns.
     */
    public LookController(boolean lookAtTarget, boolean lookAtRoute) {
        this(lookAtTarget, lookAtRoute, DEFAULT_BODY_YAW_STEP_DEGREES);
    }

    /**
     * Creates a controller with the supplied orientation sources and route-driven body-turn bound.
     * The bound must be between one and 180 degrees; head-yaw smoothing remains independently fixed for all instances.
     *
     * @throws IllegalArgumentException if {@code maxBodyYawStepDegrees} is outside the range from 1 through 180
     */
    public LookController(boolean lookAtTarget, boolean lookAtRoute, int maxBodyYawStepDegrees) {
        this(lookAtTarget, lookAtRoute, maxBodyYawStepDegrees, true);
    }

    /**
     * Creates a controller with the supplied orientation sources, route-turn bound, and target-pitch policy.
     * Set {@code lookAtTargetPitch} to {@code false} when target elevation must not rotate the entity's body, as
     * with animals whose head yaw is independently encoded; their body pitch remains zero.
     *
     * @throws IllegalArgumentException if {@code maxBodyYawStepDegrees} is outside the range from 1 through 180
     */
    public LookController(
            boolean lookAtTarget,
            boolean lookAtRoute,
            int maxBodyYawStepDegrees,
            boolean lookAtTargetPitch
    ) {
        if (maxBodyYawStepDegrees < 1 || maxBodyYawStepDegrees > 180) {
            throw new IllegalArgumentException("maxBodyYawStepDegrees must be between 1 and 180");
        }
        this.lookAtTarget = lookAtTarget;
        this.lookAtRoute = lookAtRoute;
        this.maxBodyYawStepDegrees = maxBodyYawStepDegrees;
        this.lookAtTargetPitch = lookAtTargetPitch;
    }

    /**
     * Applies orientation from the enabled route and target sources while limiting head-yaw changes.
     *
     * <p>
     * Route orientation approaches the next segment's body yaw by a bounded step and supplies head yaw and pitch only
     * when target following is disabled. A target point supplies head yaw independently and supplies body pitch only
     * when {@code lookAtTargetPitch} is enabled; otherwise target elevation cannot tilt the body. The head returns
     * gradually to body yaw after the target disappears. Entities without {@code EntityHeadYawComponent} receive no
     * target-only head rotation, and disabling pitch forces the requested pitch to zero.
     *
     * <p>
     * The desired head direction is clamped relative to body yaw and advanced by at most twelve degrees per call.
     * The component is updated before {@code trySetLocation} so its existing movement packet contains the new angle.
     * No location request is made when all encoded orientation values are unchanged, avoiding needless events and
     * broadcasts while preserving the entity's position and dimension.
     */
    @Override
    public boolean control(EntityIntelligent entity) {
        var loc = entity.getLocation();
        var lookTarget = entity.getLookTarget();
        double bodyYaw = loc.yaw();
        double pitch = loc.pitch();
        boolean shouldSetHeadYaw = false;
        double desiredHeadYaw = bodyYaw;

        if (lookAtRoute && entity.hasMoveDirection()) {
            var end = entity.getMoveDirectionEnd();
            if (end != null) {
                var routeDirection = new Vector3d(end.x() - loc.x(), end.y() - loc.y(), end.z() - loc.z());
                double desiredBodyYaw = MathUtils.getYawFromVector(routeDirection);
                bodyYaw = rotateTowards(loc.yaw(), desiredBodyYaw, maxBodyYawStepDegrees);
                if (!lookAtTarget) {
                    shouldSetHeadYaw = true;
                    desiredHeadYaw = bodyYaw;
                    if (entity.isPitchEnabled()) pitch = MathUtils.getPitchFromVector(routeDirection);
                }
            }
        }

        if (lookAtTarget && lookTarget != null) {
            // Entity-following executors supply the target eye position. Subtract this
            // entity's eye height here so target pitch compares eyes rather than feet.
            var toTarget = new Vector3d(lookTarget.x() - loc.x(), lookTarget.y() - (loc.y() + entity.getEyeHeight()), lookTarget.z() - loc.z());
            if (entity.isPitchEnabled() && lookAtTargetPitch) pitch = MathUtils.getPitchFromVector(toTarget);
            shouldSetHeadYaw = true;
            desiredHeadYaw = MathUtils.getYawFromVector(toTarget);
        } else if (lookAtTarget) {
            shouldSetHeadYaw = true;
            desiredHeadYaw = bodyYaw;
        }

        if (!entity.isPitchEnabled() || (lookAtTarget && !lookAtTargetPitch)) pitch = 0;

        boolean headYawChanged = false;
        if (shouldSetHeadYaw && entity instanceof EntityHeadYawComponent headYawComponent) {
            double currentHeadYaw = headYawComponent.getHeadYaw();
            double limitedHeadYaw = clampHeadYaw(desiredHeadYaw, bodyYaw);
            double nextHeadYaw = rotateTowards(currentHeadYaw, limitedHeadYaw, MAX_HEAD_YAW_STEP_DEGREES);
            if (Math.abs(wrapDegrees(nextHeadYaw - currentHeadYaw)) > ROTATION_EPSILON) {
                headYawComponent.setHeadYaw(nextHeadYaw);
                headYawChanged = true;
            }
        }

        if (headYawChanged || Double.compare(pitch, loc.pitch()) != 0 || Double.compare(bodyYaw, loc.yaw()) != 0) {
            entity.trySetLocation(new Location3d(loc.x(), loc.y(), loc.z(), pitch, bodyYaw, loc.dimension()));
        }
        return true;
    }

    /**
     * Moves from the current yaw toward the desired yaw by at most the supplied per-tick step.
     */
    private static double rotateTowards(double currentYaw, double desiredYaw, double maximumStep) {
        double difference = wrapDegrees(desiredYaw - currentYaw);
        double step = Math.max(-maximumStep, Math.min(maximumStep, difference));
        return wrapDegrees(currentYaw + step);
    }

    /**
     * Keeps the desired head yaw within the configured horizontal offset of the body.
     */
    private static double clampHeadYaw(double desiredYaw, double bodyYaw) {
        double offset = wrapDegrees(desiredYaw - bodyYaw);
        offset = Math.max(-MAX_HEAD_YAW_OFFSET_DEGREES, Math.min(MAX_HEAD_YAW_OFFSET_DEGREES, offset));
        return wrapDegrees(bodyYaw + offset);
    }

    /**
     * Normalizes an angle into the half-open interval from negative 180 through positive 180 degrees.
     */
    private static double wrapDegrees(double angle) {
        double wrapped = angle % 360.0;
        if (wrapped >= 180.0) {
            wrapped -= 360.0;
        } else if (wrapped < -180.0) {
            wrapped += 360.0;
        }
        return wrapped;
    }
}
