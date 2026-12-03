package org.allaymc.server.entity.ai.controller;

import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.math.location.Location3dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.mockito.ArgumentCaptor.forClass;

/**
 * {@code LookControllerTest} verifies directional head tracking, continuous yaw across angle boundaries, return-to-body
 * behavior, and suppression of unchanged updates. These cases protect client-facing rotations from snapping or
 * appearing to spin through a full revolution.
 */
class LookControllerTest {

    /**
     * Rejects head offsets outside the signed half-turn range accepted by the controller.
     * Invalid limits must fail during construction instead of silently disabling head tracking constraints.
     */
    @ParameterizedTest
    @ValueSource(ints = {-1, 181})
    void rejectsHeadYawOffsetOutsideSupportedRange(int maxHeadYawOffsetDegrees) {
        assertThrows(
                IllegalArgumentException.class,
                () -> new LookController(true, true, 20, maxHeadYawOffsetDegrees, true)
        );
    }

    /**
     * Turns the stationary body toward targets on all four horizontal sides using bounded, engine-mapped yaw.
     * These cases ensure target direction and body orientation share the same signed coordinate convention.
     */
    @ParameterizedTest
    @CsvSource({
            "1.0, 0.0, 30.0",
            "-1.0, 0.0, 70.0",
            "0.0, 1.0, 30.0",
            "0.0, -1.0, 70.0"
    })
    void stationaryBodyTurnsTowardEachHorizontalSide(
            double targetX,
            double targetZ,
            double expectedBodyYaw
    ) {
        var entity = createHeadedAnimal(50, new Vector3d(targetX, 65, targetZ), 0, 50);
        var controller = new LookController(true, true, 20, 75, true);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(expectedBodyYaw, locationCaptor.getValue().yaw(), 0.001);
        assertTrue(Math.abs(locationCaptor.getValue().yaw() - 50) <= 20.0);
    }

    /**
     * Tracks a vertically aligned target without inventing a horizontal yaw direction.
     * Pitch still approaches the target while the body retains its current heading.
     */
    @Test
    void verticallyAlignedTargetChangesPitchWithoutChangingBodyYaw() {
        var entity = createHeadedAnimal(50, new Vector3d(0, 66, 0), 0, 50);
        var controller = new LookController(true, true, 20, 75, true);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(50, locationCaptor.getValue().yaw(), 0.001);
        assertEquals(-12, locationCaptor.getValue().pitch(), 0.001);
    }

    /**
     * Keeps route-facing body yaw aligned with each cardinal movement direction even when combat target differs.
     * Route ownership prevents a simultaneous look target from turning the Skeleton away from its actual path.
     */
    @ParameterizedTest
    @CsvSource({
            "1.0, 0.0, 30.0",
            "-1.0, 0.0, 70.0",
            "0.0, 1.0, 30.0",
            "0.0, -1.0, 70.0"
    })
    void activeRouteOwnsBodyYawInEachHorizontalDirection(
            double routeX,
            double routeZ,
            double expectedBodyYaw
    ) {
        var entity = createHeadedAnimal(50, new Vector3d(0, 65, -10), 0, 50);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(routeX, 64, routeZ));
        var controller = new LookController(true, true, 20, 75, true);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(expectedBodyYaw, locationCaptor.getValue().yaw(), 0.001);
        assertTrue(Math.abs(locationCaptor.getValue().yaw() - 50) <= 20.0);
    }

    /**
     * Tracks a moving target around the Skeleton through a complete circle, including the signed yaw boundary.
     * Each body update must remain bounded and the accumulated heading must never reverse into a full spin.
     */
    @Test
    void stationaryBodyFollowsMovingTargetAroundCircleWithoutSpinning() {
        var target = new Vector3d();
        var entity = createStatefulHeadedAnimal(160, target);
        var controller = new LookController(true, true, 20, 75, true);
        double previousYaw = 160;

        for (int targetYaw = 160; targetYaw <= 560; targetYaw += 10) {
            var direction = MathUtils.getDirectionVector(targetYaw, 0);
            target.set(direction.x() * 10, 65, direction.z() * 10);
            controller.control(entity);

            double currentYaw = entity.getLocation().yaw();
            assertTrue(Math.abs(currentYaw - previousYaw) <= 20.001);
            previousYaw = currentYaw;
        }

        assertEquals(560, previousYaw, 0.001);
    }

    /**
     * Keeps target-facing head yaw within its configured offset while the active route owns body direction.
     * The target behind the movement heading must not pull the head through an unnatural rearward twist.
     */
    @Test
    void routeOwnedBodyKeepsHeadWithinConfiguredOffset() {
        var target = new Vector3d(0, 65, -10);
        var entity = createStatefulHeadedAnimal(0, target);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(0, 64, 10));
        var headYaw = (EntityHeadYawComponent) entity;
        var controller = new LookController(true, true, 20, 75, true);

        for (int tick = 0; tick < 20; tick++) {
            controller.control(entity);
        }

        assertEquals(0, entity.getLocation().yaw(), 0.001);
        assertEquals(-75, headYaw.getHeadYaw(), 0.001);
    }

    /**
     * Crosses the signed yaw boundary while the stopped body follows its target by the one-degree shortest path.
     * The continuous stored angle must not be normalized into a nearly complete turn.
     */
    @Test
    void stationaryBodyRemainsContinuousAcrossSignedBoundary() {
        var entity = createHeadedAnimal(179, new Vector3d(0, 65, -10), 0, 179);
        var controller = new LookController(true, true, 20, 75, true);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(180, locationCaptor.getValue().yaw(), 0.001);
        assertEquals(1, locationCaptor.getValue().yaw() - 179, 0.001);
    }

    /**
     * Turns the head toward an offset target by one bounded step while keeping the entity's body yaw unchanged.
     * The captured location request carries the head update through the existing movement broadcast path.
     */
    @Test
    void targetLookSmoothlyChangesHeadWithoutTurningBody() {
        var entity = createHeadedAnimal(0, new Vector3d(10, 65, 0));
        var controller = new LookController(true, false);

        controller.control(entity);

        verify((EntityHeadYawComponent) entity).setHeadYaw(-12.0);
        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(0.0, locationCaptor.getValue().x());
        assertEquals(64.0, locationCaptor.getValue().y());
        assertEquals(0.0, locationCaptor.getValue().z());
        assertEquals(0.0, locationCaptor.getValue().yaw());
        assertEquals(0.0, locationCaptor.getValue().pitch());
    }

    /**
     * Moves a head back toward body yaw gradually after the look target disappears.
     * This prevents a completed idle glance from leaving the head permanently offset.
     */
    @Test
    void missingLookTargetReturnsHeadTowardBody() {
        var entity = createHeadedAnimal(60, null);
        var controller = new LookController(true, false);

        controller.control(entity);

        verify((EntityHeadYawComponent) entity).setHeadYaw(48.0);
    }

    /**
     * Leaves the entity untouched when body, head, and pitch rotations already match their desired values.
     * Avoiding an identical location request also avoids an unnecessary move event and viewer packet.
     */
    @Test
    void unchangedRotationDoesNotRequestMovementUpdate() {
        var entity = createHeadedAnimal(0, null);
        var controller = new LookController(true, false);

        controller.control(entity);

        verify(entity, never()).trySetLocation(any());
    }

    /**
     * Tracks a target directly behind along negative Z through the full independent head-yaw range.
     * The shortest signed step must reach the rear angle without clamping the head to body yaw.
     */
    @Test
    void negativeZTargetCanReachFullIndependentHeadTurn() {
        var entity = createHeadedAnimal(-168, new Vector3d(0, 65, -10));
        var controller = new LookController(true, false);

        controller.control(entity);

        verify((EntityHeadYawComponent) entity).setHeadYaw(-180.0);
        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(0.0, locationCaptor.getValue().yaw());
    }

    /**
     * Turns toward all four cardinal targets by the shortest bounded step. The negative-Z case crosses the signed
     * boundary while retaining a nearby raw angle, so the movement packet cannot describe a full revolution.
     */
    @ParameterizedTest
    @CsvSource({
            "1.0, 0.0, -102.0, -90.0",
            "-1.0, 0.0, 102.0, 90.0",
            "0.0, 1.0, -12.0, 0.0",
            "0.0, -1.0, 168.0, 180.0"
    })
    void targetOnEachHorizontalSideUsesNearestContinuousHeading(
            double targetX,
            double targetZ,
            double initialHeadYaw,
            double expectedHeadYaw
    ) {
        var entity = createHeadedAnimal(initialHeadYaw, new Vector3d(targetX, 65, targetZ));
        var controller = new LookController(true, false);

        controller.control(entity);

        var yawCaptor = forClass(Double.class);
        verify((EntityHeadYawComponent) entity).setHeadYaw(yawCaptor.capture());
        assertEquals(expectedHeadYaw, yawCaptor.getValue(), 0.001);
        assertTrue(Math.abs(yawCaptor.getValue() - initialHeadYaw) <= 12.0);
    }

    /**
     * Interpolates across the signed boundary with a two-degree stored-value change instead of an equivalent-angle
     * jump of nearly 360 degrees. This protects the raw rotation value consumed by Bedrock movement packets.
     */
    @Test
    void headYawRemainsContinuousAcrossSignedBoundary() {
        var entity = createHeadedAnimal(179, new Vector3d(0.01745, 65, -0.99985));
        var controller = new LookController(true, false);

        controller.control(entity);

        var yawCaptor = forClass(Double.class);
        verify((EntityHeadYawComponent) entity).setHeadYaw(yawCaptor.capture());
        assertEquals(181.0, yawCaptor.getValue(), 0.001);
        assertEquals(2.0, yawCaptor.getValue() - 179.0, 0.001);
    }

    /**
     * Turns from negative one degree to positive one degree by the direct two-degree path. This guards smooth tracking
     * through zero independently of the signed half-turn boundary.
     */
    @Test
    void headYawRemainsSmoothAcrossZero() {
        var entity = createHeadedAnimal(-1.0, new Vector3d(-0.0174524064, 65, 0.9998476952));
        var controller = new LookController(true, false);

        controller.control(entity);

        var yawCaptor = forClass(Double.class);
        verify((EntityHeadYawComponent) entity).setHeadYaw(yawCaptor.capture());
        assertEquals(1.0, yawCaptor.getValue(), 0.001);
        assertEquals(2.0, yawCaptor.getValue() + 1.0, 0.001);
    }

    /**
     * Smooths pitch toward targets above and below the entity with symmetric signed steps.
     * The head-yaw component remains independently controlled while pitch uses the body orientation field.
     */
    @Test
    void targetPitchMovesSmoothlyAboveAndBelow() {
        var above = createHeadedAnimal(0, new Vector3d(0, 66, 0));
        var below = createHeadedAnimal(0, new Vector3d(0, 64, 0));
        var controller = new LookController(true, false);

        controller.control(above);
        controller.control(below);

        var aboveLocation = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(above).trySetLocation(aboveLocation.capture());
        assertEquals(-12.0, aboveLocation.getValue().pitch());
        var belowLocation = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(below).trySetLocation(belowLocation.capture());
        assertEquals(12.0, belowLocation.getValue().pitch());
    }

    /**
     * Reaches the full downward pitch endpoint without overshooting its supported range.
     * This protects vertical target tracking when the entity is already near the pitch limit.
     */
    @Test
    void targetPitchReachesFullDownwardRange() {
        var entity = createHeadedAnimal(0, new Vector3d(0, 64, 0), 84);
        var controller = new LookController(true, false);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(90.0, locationCaptor.getValue().pitch());
    }

    /**
     * Follows a sharply changed route direction without snapping the body to the segment in one control tick.
     * The bound preserves coherent route-facing movement while avoiding abrupt turns between nearby destinations.
     */
    @Test
    void routeTurnsBodyYawByBoundedStep() {
        var entity = createHeadedAnimal(0, null);
        var routeEnd = new Vector3d(10, 64, 0);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(routeEnd);
        var controller = new LookController(false, true, 24);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        double desiredYaw = MathUtils.getYawFromVector(new Vector3d(10, 0, 0));
        assertEquals(Math.copySign(24.0, desiredYaw), locationCaptor.getValue().yaw());
    }

    /**
     * Keeps route-driven body yaw continuous when its desired heading crosses the signed boundary. The body and head
     * share the same turn calculation, so both movement angles must retain their small numeric change.
     */
    @Test
    void routeBodyYawRemainsContinuousAcrossSignedBoundary() {
        var entity = createHeadedAnimal(179.0, null, 0.0, 179.0);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(0.01745, 64, -0.99985));
        var controller = new LookController(false, true, 12);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(181.0, locationCaptor.getValue().yaw(), 0.001);
        assertEquals(2.0, locationCaptor.getValue().yaw() - 179.0, 0.001);
    }

    /**
     * Keeps direct route alignment for existing controller construction that does not request gradual body turns.
     * This guards non-passive registrations against inheriting the farm-animal rotation profile.
     */
    @Test
    void defaultConstructorKeepsDirectRouteAlignment() {
        var entity = createHeadedAnimal(0, null);
        var routeEnd = new Vector3d(10, 64, 0);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.getMoveDirectionEnd()).thenReturn(routeEnd);
        var controller = new LookController(false, true);

        controller.control(entity);

        var locationCaptor = forClass(org.allaymc.api.math.location.Location3dc.class);
        verify(entity).trySetLocation(locationCaptor.capture());
        assertEquals(MathUtils.getYawFromVector(new Vector3d(10, 0, 0)), locationCaptor.getValue().yaw());
    }

    /**
     * Creates an intelligent test animal with an independent head-yaw component and configurable look target.
     */
    private EntityIntelligent createHeadedAnimal(double headYaw, Vector3dc lookTarget) {
        return createHeadedAnimal(headYaw, lookTarget, 0);
    }

    /**
     * Creates an intelligent test animal with the requested independent head and body pitch state.
     */
    private EntityIntelligent createHeadedAnimal(double headYaw, Vector3dc lookTarget, double pitch) {
        return createHeadedAnimal(headYaw, lookTarget, pitch, 0.0);
    }

    /**
     * Creates a headed test animal with the requested head yaw, body yaw, pitch, and look target.
     */
    private EntityIntelligent createHeadedAnimal(
            double headYaw,
            Vector3dc lookTarget,
            double pitch,
            double bodyYaw
    ) {
        var entity = mock(EntityIntelligent.class, withSettings().extraInterfaces(EntityHeadYawComponent.class));
        when(entity.getLocation()).thenReturn(new Location3d(0, 64, 0, pitch, bodyYaw, null));
        when(entity.getLookTarget()).thenReturn(lookTarget);
        when(entity.getEyeHeight()).thenReturn(1.0);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(entity.hasMoveDirection()).thenReturn(false);
        when(((EntityHeadYawComponent) entity).getHeadYaw()).thenReturn(headYaw);
        when(entity.trySetLocation(any())).thenReturn(true);
        return entity;
    }

    /**
     * Creates a headed test entity whose mutable location and head angle retain controller updates between ticks.
     */
    private EntityIntelligent createStatefulHeadedAnimal(double yaw, Vector3dc lookTarget) {
        var entity = mock(EntityIntelligent.class, withSettings().extraInterfaces(EntityHeadYawComponent.class));
        var location = new AtomicReference<>(new Location3d(0, 64, 0, 0, yaw, null));
        var headYaw = new AtomicReference<>(yaw);
        var headYawComponent = (EntityHeadYawComponent) entity;
        when(entity.getLocation()).thenAnswer(invocation -> location.get());
        when(entity.getLookTarget()).thenReturn(lookTarget);
        when(entity.getEyeHeight()).thenReturn(1.0);
        when(entity.isPitchEnabled()).thenReturn(true);
        when(entity.hasMoveDirection()).thenReturn(false);
        when(headYawComponent.getHeadYaw()).thenAnswer(invocation -> headYaw.get());
        doAnswer(invocation -> {
            headYaw.set(invocation.getArgument(0));
            return null;
        }).when(headYawComponent).setHeadYaw(anyDouble());
        doAnswer(invocation -> {
            location.set(new Location3d(invocation.getArgument(0, Location3dc.class)));
            return true;
        }).when(entity).trySetLocation(any());
        return entity;
    }
}
