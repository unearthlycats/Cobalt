package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.player.GameMode;
import org.joml.primitives.AABBd;
import org.joml.Vector3d;

/**
 * {@code GoatRamTargetSensor} observes a nearby living entity only after that entity remains nearly stationary for
 * three seconds. The local physics index bounds discovery, and the cooldown memory prevents repeated charges against
 * the same nearby target during one recovery interval.
 *
 * <p>
 * The sensor remembers one candidate and its last sampled position rather than allocating per-target timers. A changed
 * candidate or movement beyond a small horizontal threshold restarts the stationary observation window; dead entities,
 * goats, creative players, distant targets, and obstructed targets cannot enter the ram target memory.
 */
public class GoatRamTargetSensor implements Sensor {

    /**
     * Nearby target discovery radius in blocks.
     */
    private static final double RANGE = 8;
    /**
     * Recheck interval in entity AI ticks.
     */
    private static final int PERIOD = 10;
    /**
     * Required stationary observation duration in entity ticks.
     */
    private static final int STATIONARY_TICKS = 30;
    /**
     * Squared sampled movement tolerance in blocks.
     */
    private static final double MOVEMENT_TOLERANCE_SQUARED = 0.04;

    /**
     * Runtime ID currently being observed for a stationary window.
     */
    private Long observedTargetId;
    /**
     * Last sampled position of the observed candidate.
     */
    private Vector3d observedPosition;
    /**
     * Stationary entity ticks accumulated for that candidate.
     */
    private int stationaryTicks;

    /**
     * Selects a nearby stationary living target or clears expired ram intent.
     */
    @Override
    public void sense(EntityIntelligent goat) {
        if (goat.getTick() < goat.getMemoryStorage().get(MemoryTypes.GOAT_RAM_COOLDOWN_UNTIL)) {
            goat.getMemoryStorage().clear(MemoryTypes.ATTACK_TARGET);
            resetObservation();
            return;
        }
        var location = goat.getLocation();
        var bounds = new AABBd(
                location.x() - RANGE, location.y() - RANGE, location.z() - RANGE,
                location.x() + RANGE, location.y() + RANGE, location.z() + RANGE
        );
        EntityLiving nearest = null;
        double nearestDistanceSquared = RANGE * RANGE;
        for (var candidate : goat.getDimension().getEntityManager().getPhysicsService()
                .computeCollidingEntities(bounds)) {
            if (!(candidate instanceof EntityLiving living)
                    || candidate == goat
                    || candidate.isDead()
                    || candidate.getEntityType() == goat.getEntityType()
                    || candidate instanceof EntityPlayer player && !isCombatMode(player)) {
                continue;
            }
            double distanceSquared = location.distanceSquared(candidate.getLocation());
            if (distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(goat, candidate)) {
                continue;
            }
            nearest = living;
            nearestDistanceSquared = distanceSquared;
        }

        if (nearest == null) {
            goat.getMemoryStorage().clear(MemoryTypes.ATTACK_TARGET);
            resetObservation();
            return;
        }
        var targetPosition = nearest.getLocation();
        if (observedTargetId == null || observedTargetId != nearest.getRuntimeId()) {
            observedTargetId = nearest.getRuntimeId();
            observedPosition = new Vector3d(targetPosition.x(), targetPosition.y(), targetPosition.z());
            stationaryTicks = 0;
        } else if (observedPosition.distanceSquared(targetPosition) <= MOVEMENT_TOLERANCE_SQUARED) {
            stationaryTicks += PERIOD;
            observedPosition.set(targetPosition.x(), targetPosition.y(), targetPosition.z());
        } else {
            stationaryTicks = 0;
            observedPosition.set(targetPosition.x(), targetPosition.y(), targetPosition.z());
        }

        goat.getMemoryStorage().put(
                MemoryTypes.ATTACK_TARGET,
                stationaryTicks >= STATIONARY_TICKS ? nearest.getRuntimeId() : null
        );
    }

    /**
     * Returns the interval between candidate observations.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }

    /**
     * Clears candidate identity and stationary timing after eligibility ends.
     */
    private void resetObservation() {
        observedTargetId = null;
        observedPosition = null;
        stationaryTicks = 0;
    }

    /**
     * Restricts player targets to survival and adventure modes.
     */
    private static boolean isCombatMode(EntityPlayer player) {
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }
}
