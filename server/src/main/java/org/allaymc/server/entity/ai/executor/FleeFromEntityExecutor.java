package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3d;

import java.util.Objects;

/**
 * {@code FleeFromEntityExecutor} creates a ground-navigation goal away from a sensed fear target. The goal remains
 * stable while the threat moves less than two blocks, leaving obstacle avoidance to the shared route finder.
 *
 * <p>
 * The owning behavior must claim movement and receive a higher priority than ambient navigation or pursuit. The
 * executor releases its route when fear memory clears; it does not attack the threat or directly replace velocity.
 *
 * <p>
 * The executor retains the selected runtime ID, threat position, and mutable escape vector between behavior ticks.
 * Sensor refreshes that write the same numeric ID must not replace the path, so identity uses value equality; a moved
 * threat refreshes the destination only after the configured displacement, avoiding repeated path searches.
 */
public class FleeFromEntityExecutor implements BehaviorExecutor {

    /**
     * Horizontal escape distance in blocks.
     */
    private static final double ESCAPE_DISTANCE = 8;
    /**
     * Threat displacement squared that justifies changing the escape goal.
     */
    private static final double THREAT_REFRESH_DISTANCE_SQUARED = 4;

    /**
     * Last threat runtime ID used to select the escape goal.
     */
    private Long threatId;
    /**
     * Reused position from which the current escape vector was calculated.
     */
    private Vector3d lastThreatPosition;
    /**
     * Reused movement destination retained by the route finder.
     */
    private Vector3d escapeTarget;

    /**
     * Clears prior threat geometry and installs the configured ground-escape movement speed.
     * A new scheduler activation starts a fresh route decision while leaving the sensor-owned fear memory untouched.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        threatId = null;
        lastThreatPosition = null;
        escapeTarget = null;
        entity.setMovementSpeed(0.30f);
    }

    /**
     * Moves away from the current threat with one retained route goal and ends when fear memory clears.
     * A missing, dead, or cross-dimension threat releases movement intent; otherwise only changed identity or material
     * threat displacement requests a new route, and the behavior keeps running while the sensor retains fear memory.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        var targetId = entity.getMemoryStorage().get(MemoryTypes.FEAR_TARGET);
        if (targetId == null) {
            clearState(entity);
            return false;
        }
        var threat = entity.getDimension().getEntityManager().getEntity(targetId);
        if (threat == null || threat.isDead() || threat.getDimension() != entity.getDimension()) {
            clearState(entity);
            return false;
        }

        var threatLocation = threat.getLocation();
        if (escapeTarget == null || !Objects.equals(threatId, targetId)
                || lastThreatPosition.distanceSquared(threatLocation) >= THREAT_REFRESH_DISTANCE_SQUARED) {
            var entityLocation = entity.getLocation();
            double awayX = entityLocation.x() - threatLocation.x();
            double awayZ = entityLocation.z() - threatLocation.z();
            double length = Math.sqrt(awayX * awayX + awayZ * awayZ);
            if (length < 1.0E-6) {
                // Choose a deterministic escape direction when the horizontal vector cannot be normalized.
                awayX = 1;
                awayZ = 0;
                length = 1;
            }
            if (escapeTarget == null) {
                escapeTarget = new Vector3d();
                lastThreatPosition = new Vector3d();
            }
            escapeTarget.set(
                    entityLocation.x() + awayX / length * ESCAPE_DISTANCE,
                    entityLocation.y(),
                    entityLocation.z() + awayZ / length * ESCAPE_DISTANCE
            );
            lastThreatPosition.set(threatLocation.x(), threatLocation.y(), threatLocation.z());
            threatId = targetId;
            EntityControlHelper.setRouteTarget(entity, escapeTarget);
        }
        return true;
    }

    /**
     * Releases route intent when a higher-priority behavior interrupts the escape.
     * The sensor continues to own {@code FEAR_TARGET}, allowing the scheduler to reconsider fleeing after the
     * interrupting action relinquishes movement controls.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        clearState(entity);
    }

    /**
     * Releases route state after threat observation ends.
     * Normal completion also drops retained geometry so a later fear episode cannot inherit the prior route goal.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        clearState(entity);
        threatId = null;
        lastThreatPosition = null;
        escapeTarget = null;
    }

    /**
     * Clears the route without changing the sensor-owned fear target.
     * Removing the movement segment stops the controller before another behavior or a later sensor scan chooses work.
     */
    private void clearState(EntityIntelligent entity) {
        EntityControlHelper.removeRouteTarget(entity);
    }
}
