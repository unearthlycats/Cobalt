package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;

/**
 * {@code LookController} derives body yaw, head yaw, and pitch from route and look-target memories.
 * A valid route owns body yaw while movement is active; an optional stopped-target policy lets a stationary entity
 * turn its body toward its target instead of twisting its head through a full revolution.
 *
 * <p>
 * Route-derived body yaw follows the next movement segment with a caller-selected per-tick turn bound. Target tracking
 * can instead turn the body toward a stationary target when no route segment owns orientation. A configurable head
 * offset keeps the head inside a comfortable range of that body direction; the body then takes over large turns.
 * Existing constructors preserve route-only body steering and unrestricted target head yaw, while profiles that need
 * coordinated combat aiming opt into both target-body steering and a head limit.
 *
 * <p>
 * Yaw differences are normalized before bounded interpolation, but resulting angles remain continuous across signed
 * boundaries. Target pitch is measured from eye positions and approaches its destination gradually; callers can disable
 * target pitch when elevation should not tilt the body. The controller updates independent head yaw before requesting
 * a location change, allowing the existing movement broadcast to synchronize both rotations without redundant packets.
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
    private static final int UNRESTRICTED_HEAD_YAW_OFFSET_DEGREES = 180; // disables body-relative head clamping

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
     * {@code maxBodyYawStepDegrees} sets the maximum body-yaw turn per control tick.
     */
    private final int maxBodyYawStepDegrees;

    /**
     * {@code maxHeadYawOffsetDegrees} limits the shortest-path offset between target-facing head and body.
     */
    private final int maxHeadYawOffsetDegrees;

    /**
     * {@code turnBodyTowardTargetWhenStopped} gives target yaw body control only without a route segment.
     */
    private final boolean turnBodyTowardTargetWhenStopped;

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
        this(
                lookAtTarget,
                lookAtRoute,
                maxBodyYawStepDegrees,
                lookAtTargetPitch,
                UNRESTRICTED_HEAD_YAW_OFFSET_DEGREES,
                false
        );
    }

    /**
     * Creates a controller with bounded head offset and optional target-driven body turns while stopped.
     * Routes continue to own body yaw during movement; target yaw owns it only when no usable route segment exists.
     *
     * @param lookAtTarget whether a look target supplies head yaw and target pitch
     * @param lookAtRoute whether an active route supplies body yaw
     * @param maxBodyYawStepDegrees maximum body-yaw change per control tick
     * @param maxHeadYawOffsetDegrees maximum shortest-path head offset from body yaw
     * @param turnBodyTowardTargetWhenStopped whether the target steers body yaw without an enabled route segment
     * @throws IllegalArgumentException if the body step is outside 1 through 180 or the head offset is outside 0
     *                                  through 180 degrees
     */
    public LookController(
            boolean lookAtTarget,
            boolean lookAtRoute,
            int maxBodyYawStepDegrees,
            int maxHeadYawOffsetDegrees,
            boolean turnBodyTowardTargetWhenStopped
    ) {
        this(
                lookAtTarget,
                lookAtRoute,
                maxBodyYawStepDegrees,
                true,
                maxHeadYawOffsetDegrees,
                turnBodyTowardTargetWhenStopped
        );
    }

    /**
     * Validates shared angle limits and stores how target tracking participates in body orientation.
     * The head offset uses the shortest signed difference, while target-driven body turning remains subordinate to a
     * route segment whenever both orientation sources are available.
     *
     * @throws IllegalArgumentException if either angle limit is outside its supported range
     */
    private LookController(
            boolean lookAtTarget,
            boolean lookAtRoute,
            int maxBodyYawStepDegrees,
            boolean lookAtTargetPitch,
            int maxHeadYawOffsetDegrees,
            boolean turnBodyTowardTargetWhenStopped
    ) {
        if (maxBodyYawStepDegrees < 1 || maxBodyYawStepDegrees > 180) {
            throw new IllegalArgumentException("maxBodyYawStepDegrees must be between 1 and 180");
        }
        if (maxHeadYawOffsetDegrees < 0 || maxHeadYawOffsetDegrees > 180) {
            throw new IllegalArgumentException("maxHeadYawOffsetDegrees must be between 0 and 180");
        }
        this.lookAtTarget = lookAtTarget;
        this.lookAtRoute = lookAtRoute;
        this.maxBodyYawStepDegrees = maxBodyYawStepDegrees;
        this.lookAtTargetPitch = lookAtTargetPitch;
        this.maxHeadYawOffsetDegrees = maxHeadYawOffsetDegrees;
        this.turnBodyTowardTargetWhenStopped = turnBodyTowardTargetWhenStopped;
    }

    /**
     * Applies orientation from the enabled route and target sources while limiting head-yaw changes.
     *
     * <p>
     * Route orientation approaches the next segment's body yaw by a bounded step and has priority over target-driven
     * body turns. When no route segment is available, the optional stopped-target policy approaches target yaw instead.
     * The head tracks the same target on the shortest signed path, limited to {@code maxHeadYawOffsetDegrees} from the
     * body; after target loss it eases back toward body yaw. Target elevation changes body pitch only when
     * {@code lookAtTargetPitch} is enabled. Entities without {@code EntityHeadYawComponent} receive no independent
     * head rotation, but retain body and pitch updates.
     *
     * <p>
     * The shortest signed difference is wrapped before the turn bound is applied, but the new yaw is not wrapped
     * afterward. Keeping equivalent angles continuous means a transition from {@code 179} to {@code 181} remains a
     * two-degree packet change instead of appearing as a transition from {@code 179} to {@code -179}.
     *
     * <p>
     * Head yaw and enabled pitch approach their destinations by bounded amounts; pitch is linear rather than circular.
     * The component is updated before {@code trySetLocation} so its movement packet contains the new head angle. No
     * location request is made when all encoded orientation values are unchanged, avoiding needless events and
     * broadcasts while preserving position and dimension.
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
        boolean routeControlsBodyYaw = false;
        boolean hasTargetYaw = false;
        double desiredTargetYaw = bodyYaw;
        Vector3d targetDirection = null;

        if (lookAtRoute && entity.hasMoveDirection()) {
            var end = entity.getMoveDirectionEnd();
            if (end != null) {
                var routeDirection = new Vector3d(end.x() - loc.x(), end.y() - loc.y(), end.z() - loc.z());
                double desiredBodyYaw = MathUtils.getYawFromVector(routeDirection);
                bodyYaw = rotateTowards(loc.yaw(), desiredBodyYaw, maxBodyYawStepDegrees);
                routeControlsBodyYaw = true;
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
            targetDirection = new Vector3d(
                    lookTarget.x() - loc.x(),
                    lookTarget.y() - (loc.y() + entity.getEyeHeight()),
                    lookTarget.z() - loc.z()
            );
            hasTargetYaw = targetDirection.x() != 0 || targetDirection.z() != 0;
            if (hasTargetYaw) {
                desiredTargetYaw = MathUtils.getYawFromVector(targetDirection);
            }
            if (entity.isPitchEnabled() && lookAtTargetPitch) {
                desiredPitch = MathUtils.getPitchFromVector(targetDirection);
            } else {
                desiredPitch = 0;
            }
            shouldUpdatePitch = true;
            shouldSetHeadYaw = true;
            desiredHeadYaw = hasTargetYaw ? desiredTargetYaw : bodyYaw;
            if (turnBodyTowardTargetWhenStopped && !routeControlsBodyYaw && hasTargetYaw) {
                bodyYaw = rotateTowards(loc.yaw(), desiredTargetYaw, maxBodyYawStepDegrees);
            }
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
            if (hasTargetYaw) {
                double targetOffset = wrapYawDifference(desiredHeadYaw - bodyYaw);
                targetOffset = Math.max(
                        -maxHeadYawOffsetDegrees,
                        Math.min(maxHeadYawOffsetDegrees, targetOffset)
                );
                desiredHeadYaw = bodyYaw + targetOffset;
            }
            double currentHeadYaw = headYawComponent.getHeadYaw();
            // A limited head must keep pace with bounded body turns so its permitted offset remains reachable.
            double headYawStep = maxHeadYawOffsetDegrees == UNRESTRICTED_HEAD_YAW_OFFSET_DEGREES
                    ? MAX_HEAD_YAW_STEP_DEGREES
                    : Math.max(MAX_HEAD_YAW_STEP_DEGREES, maxBodyYawStepDegrees);
            double nextHeadYaw = rotateTowards(currentHeadYaw, desiredHeadYaw, headYawStep);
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
