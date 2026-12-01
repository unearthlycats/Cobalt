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
 * the independent head-yaw component when present. Its yaw values remain continuous across signed-angle boundaries so
 * packet updates do not turn a short crossing into a full spin.
 *
 * <p>
 * Route-derived body yaw follows the next movement segment with a caller-selected per-tick turn bound. Existing callers
 * retain direct route alignment by using the default bound; passive-animal registrations select a smaller step. A look
 * target changes head yaw without turning the body, and the controller follows the full signed yaw range by a bounded
 * amount per control tick. It wraps only the angular difference, then retains the resulting unwrapped angle for the
 * next update.
 * When target following has no target, the head eases back toward the current body direction; entities without the
 * head-yaw component retain their existing independent-rotation limitation.
 *
 * <p>
 * Target pitch is measured from the entity's eye position when enabled and approaches the desired angle gradually;
 * route pitch is available only when target following is disabled. Callers can disable target pitch when looking
 * should turn only the head horizontally; those entities end with zero body pitch. The controller requests a location update only when body
 * yaw, pitch, or head yaw changes, allowing the existing move broadcast to synchronize changed head rotation without
 * emitting redundant movement packets for unchanged orientation.
 *
 * @author daoge_cmd
 */
public class LookController implements Controller {

    /**
     * {@code DEFAULT_BODY_YAW_STEP_DEGREES} preserves immediate route alignment for existing callers.
     * {@code MAX_HEAD_YAW_STEP_DEGREES} and {@code MAX_TARGET_PITCH_STEP_DEGREES} bound target tracking on their
     * respective axes, preventing abrupt turns while retaining the full supported yaw and pitch ranges.
     */
    private static final int DEFAULT_BODY_YAW_STEP_DEGREES = 180;
    private static final double MAX_HEAD_YAW_STEP_DEGREES = 12.0;
    private static final double MAX_TARGET_PITCH_STEP_DEGREES = 12.0;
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
     * when {@code lookAtTargetPitch} is enabled; otherwise target elevation cannot tilt the body. Head yaw follows
     * the shortest signed angular path without a body-relative clamp, so targets in either horizontal hemisphere
     * remain trackable while body yaw stays route-driven. The head returns gradually to body yaw after the target
     * disappears. Entities without {@code EntityHeadYawComponent} receive no target-only head rotation.
     *
     * <p>
     * The shortest signed difference is wrapped before the turn bound is applied, but the new yaw is not wrapped
     * afterward. Keeping equivalent angles continuous means a transition from {@code 179} to {@code 181} remains a
     * two-degree packet change instead of appearing as a transition from {@code 179} to {@code -179}.
     *
     * <p>
     * The desired head yaw advances by at most twelve degrees per call, and enabled target or route pitch approaches
     * its desired value by the same bounded amount without treating pitch as a circular angle. The component is
     * updated before {@code trySetLocation} so the existing movement packet contains the new head angle. No location
     * request is made when all encoded orientation values are unchanged, avoiding needless events and broadcasts
     * while preserving the entity's position and dimension.
     */
    @Override
    public boolean control(EntityIntelligent entity) {
        var loc = entity.getLocation();
        var lookTarget = entity.getLookTarget();
        double bodyYaw = loc.yaw();
        double pitch = loc.pitch();
        double desiredPitch = pitch;
        boolean shouldUpdatePitch = false;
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
                    desiredPitch = MathUtils.getPitchFromVector(routeDirection);
                    shouldUpdatePitch = true;
                }
            }
        }

        if (lookAtTarget && lookTarget != null) {
            // Entity-following executors supply the target eye position. Subtract this
            // entity's eye height here so target pitch compares eyes rather than feet.
            var toTarget = new Vector3d(lookTarget.x() - loc.x(), lookTarget.y() - (loc.y() + entity.getEyeHeight()), lookTarget.z() - loc.z());
            if (entity.isPitchEnabled() && lookAtTargetPitch) {
                desiredPitch = MathUtils.getPitchFromVector(toTarget);
            } else {
                desiredPitch = 0;
            }
            shouldUpdatePitch = true;
            shouldSetHeadYaw = true;
            desiredHeadYaw = MathUtils.getYawFromVector(toTarget);
        } else if (lookAtTarget) {
            shouldSetHeadYaw = true;
            desiredHeadYaw = bodyYaw;
            desiredPitch = 0;
            shouldUpdatePitch = true;
        }

        if (!entity.isPitchEnabled() || (lookAtTarget && !lookAtTargetPitch)) {
            pitch = 0;
        } else if (shouldUpdatePitch) {
            pitch = moveTowards(loc.pitch(), desiredPitch, MAX_TARGET_PITCH_STEP_DEGREES);
        }

        boolean headYawChanged = false;
        if (shouldSetHeadYaw && entity instanceof EntityHeadYawComponent headYawComponent) {
            double currentHeadYaw = headYawComponent.getHeadYaw();
            double nextHeadYaw = rotateTowards(currentHeadYaw, desiredHeadYaw, MAX_HEAD_YAW_STEP_DEGREES);
            if (Math.abs(wrapYawDifference(nextHeadYaw - currentHeadYaw)) > ROTATION_EPSILON) {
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
     * Advances yaw by at most the supplied step along the shortest angular difference. The difference is normalized
     * before clamping, so equivalent signed target angles still select the smaller turn. The result is added to the
     * current value without normalization; {@code Location3d}, {@code EntityHeadYawComponent}, and
     * {@code PacketEncoder_v766} preserve that continuous representation in movement updates, preventing a small
     * crossing of {@code -180} and {@code 180} from becoming an almost full-turn packet delta. At an exact half-turn
     * tie, the negative direction selected by {@code wrapYawDifference} is used.
     */
    private static double rotateTowards(double currentYaw, double desiredYaw, double maximumStep) {
        double difference = wrapYawDifference(desiredYaw - currentYaw);
        double step = Math.max(-maximumStep, Math.min(maximumStep, difference));
        return currentYaw + step;
    }

    /**
     * Moves a non-circular pitch angle toward its target by at most one control step.
     */
    private static double moveTowards(double current, double target, double maximumStep) {
        double difference = target - current;
        double step = Math.max(-maximumStep, Math.min(maximumStep, difference));
        return current + step;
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
}
