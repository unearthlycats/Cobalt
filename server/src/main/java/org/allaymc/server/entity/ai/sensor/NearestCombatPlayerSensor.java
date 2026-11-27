package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.player.GameMode;

/**
 * {@code NearestCombatPlayerSensor} stores the nearest visible survival or adventure player as a combat target.
 * Ambient player observation uses {@code NEAREST_PLAYER} separately, so a Creative player can be noticed without
 * entering an aggressive executor's target memory.
 *
 * <p>
 * The scan runs on its configured interval and only considers controlled players in the entity's current dimension.
 * Squared three-dimensional distance avoids a square root per candidate, and visibility uses the shared perception
 * check. Each scan replaces the previous target with the best eligible runtime ID or {@code null}, preventing hostile
 * behaviors from retaining stale player positions when a player leaves, dies, changes game mode, or moves behind cover.
 */
public class NearestCombatPlayerSensor implements Sensor {

    /**
     * Maximum combat sensing radius in blocks.
     */
    private final double range;
    /**
     * Sensing interval in behavior-group ticks.
     */
    private final int period;

    /**
     * Creates a visible combat-player sensor with the supplied range and scan interval.
     */
    public NearestCombatPlayerSensor(double range, int period) {
        this.range = range;
        this.period = period;
    }

    /**
     * Replaces {@code ATTACK_TARGET} with the nearest visible survival/adventure player, or clears it when no player
     * qualifies. Equal-distance candidates retain collection order because only strictly nearer players replace the
     * current selection.
     */
    @Override
    public void sense(EntityIntelligent entity) {
        var entityLocation = entity.getLocation();
        double rangeSquared = range * range;
        EntityPlayer nearest = null;
        double nearestDistanceSquared = Double.MAX_VALUE;
        for (var player : entity.getDimension().getPlayers()) {
            var candidate = player.getControlledEntity();
            if (candidate == null || candidate.isDead() || candidate.isPhantom()) {
                continue;
            }
            var gameMode = candidate.getGameMode();
            if (gameMode != GameMode.SURVIVAL && gameMode != GameMode.ADVENTURE) {
                continue;
            }
            double distanceSquared = entityLocation.distanceSquared(candidate.getLocation());
            if (distanceSquared > rangeSquared || distanceSquared >= nearestDistanceSquared
                    || !EntityPerception.hasLineOfSight(entity, candidate)) {
                continue;
            }
            nearest = candidate;
            nearestDistanceSquared = distanceSquared;
        }
        entity.getMemoryStorage().put(
                MemoryTypes.ATTACK_TARGET,
                nearest == null ? null : nearest.getRuntimeId()
        );
    }

    /**
     * Returns the configured interval between target scans.
     */
    @Override
    public int getPeriod() {
        return period;
    }
}
