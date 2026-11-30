package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.server.entity.component.animal.TameableAnimalData;
import org.joml.Vector3d;

import java.util.Objects;

/**
 * {@code CatTemptationSensor} selects visible players holding raw cod or raw salmon for an untamed Cat and detects
 * movement that frightens it during close approach. Fish, player movement, and recovery are separate conditions, so
 * sneaking alone never creates attraction and a frightened Cat does not immediately resume following.
 *
 * <p>
 * The sensor clears temptation for tamed Cats and when no eligible player remains, preventing stale attraction from
 * pulling a pet away from its owner. A changed target is stored in {@code NEAREST_FEEDING_PLAYER} and schedules one
 * sequential metadata broadcast, while close sprinting, jumping, or meaningful movement writes {@code FEAR_TARGET} and
 * starts a time-based recovery interval; the same player remains feared while still the nearest visible fish-holder.
 *
 * <p>
 * Candidate selection uses three-dimensional range, current-dimension controlled players, and the shared eye-to-eye
 * visibility check. Movement velocity is checked alongside displacement between observations, filtering small network
 * jitter without requiring the player to sneak. The behavior group refreshes observations periodically, while the
 * follow and flee executors own route retention between scans.
 */
public class CatTemptationSensor implements Sensor {

    /**
     * Maximum fish-attraction range in blocks.
     */
    private static final double RANGE = 16;
    /**
     * Observation interval in behavior-group ticks.
     */
    private static final int PERIOD = 10;
    /**
     * Close distance at which quick player movement frightens an approaching Cat.
     */
    private static final double FEAR_RANGE_SQUARED = 36;
    /**
     * Horizontal speed squared above which a nearby player's motion is considered frightening.
     */
    private static final double FEAR_SPEED_SQUARED = 0.01;
    /**
     * Minimum position displacement squared between scans that counts as a sudden movement.
     */
    private static final double FEAR_DISPLACEMENT_SQUARED = 0.25;
    /**
     * Entity ticks a Cat waits after a frightening movement before considering fish temptation again.
     */
    private static final long RECOVERY_TICKS = 100;

    /**
     * Player currently supplying the retained position sample.
     */
    private Long trackedPlayerId;
    /**
     * Last sampled position of {@code trackedPlayerId}.
     */
    private Vector3d trackedPlayerPosition;
    /**
     * Entity tick when the retained player position was sampled.
     */
    private long trackedPositionTick;
    /**
     * Earliest entity tick when this Cat can follow the same frightening fish-holder again.
     * While that player remains the nearest visible fish-holder, the sensor retains its fear target until this tick.
     */
    private long recoveryUntilTick;

    /**
     * Selects the nearest raw-fish holder and publishes metadata only when attraction state changes. Selection uses
     * the inclusive three-dimensional 16-block range and rejects dead, phantom, non-fish-holding, or occluded
     * candidates. A close player who sprints, jumps, or moves meaningfully frightens the Cat and starts recovery;
     * sneaking is not an attraction requirement.
     *
     * <p>
     * Untamed Cats follow the selected ID through a separate cautious-speed behavior; this sensor owns only
     * observation memory. Runtime IDs let that executor resolve the current entity, and changed attraction memory
     * queues one sequential broadcast so the Bedrock flag and movement decision reflect the same scan.
     */
    @Override
    public void sense(EntityIntelligent cat) {
        var memory = cat.getMemoryStorage();
        Long selectedId = null;
        Long fearId = null;
        if (!TameableAnimalData.isTamed(cat)) {
            double rangeSquared = RANGE * RANGE;
            double nearestDistanceSquared = rangeSquared;
            EntityPlayer nearest = null;
            for (var player : cat.getDimension().getPlayers()) {
                var candidate = player.getControlledEntity();
                if (candidate == null || candidate.isDead() || candidate.isPhantom()) {
                    continue;
                }
                var heldItem = candidate.getItemInHand();
                if (!isRawFish(heldItem)) {
                    continue;
                }
                double distanceSquared = cat.getLocation().distanceSquared(candidate.getLocation());
                if (distanceSquared >= nearestDistanceSquared
                        || !EntityPerception.hasLineOfSight(cat, candidate)) {
                    continue;
                }
                nearestDistanceSquared = distanceSquared;
                nearest = candidate;
            }
            if (nearest != null) {
                long currentTick = cat.getTick();
                long candidateId = nearest.getRuntimeId();
                boolean closeEnoughToScare = cat.getLocation().distanceSquared(nearest.getLocation())
                        <= FEAR_RANGE_SQUARED;
                if (closeEnoughToScare && hasFrighteningMovement(nearest, candidateId, currentTick)) {
                    fearId = candidateId;
                    recoveryUntilTick = currentTick + RECOVERY_TICKS;
                } else if (currentTick < recoveryUntilTick && trackedPlayerId != null
                        && trackedPlayerId == candidateId) {
                    fearId = candidateId;
                } else if (currentTick >= recoveryUntilTick) {
                    selectedId = candidateId;
                }
            } else {
                trackedPlayerId = null;
                trackedPlayerPosition = null;
            }
        } else {
            trackedPlayerId = null;
            trackedPlayerPosition = null;
            recoveryUntilTick = 0;
        }

        Long previousId = memory.get(MemoryTypes.NEAREST_FEEDING_PLAYER);
        if (!Objects.equals(previousId, selectedId)) {
            memory.put(MemoryTypes.NEAREST_FEEDING_PLAYER, selectedId);
            cat.getBehaviorGroup().addSyncedAction(cat::broadcastState);
        }
        Long previousFearId = memory.get(MemoryTypes.FEAR_TARGET);
        if (!Objects.equals(previousFearId, fearId)) {
            memory.put(MemoryTypes.FEAR_TARGET, fearId);
        }
    }

    /**
     * Returns whether a nearby player moved quickly enough to frighten the Cat, then retains the current position for
     * comparison on the next scan. Sprinting and upward motion are immediate cues; position sampling catches sudden
     * displacement even when a network update no longer reports the original velocity.
     */
    private boolean hasFrighteningMovement(EntityPlayer player, long playerId, long currentTick) {
        var location = player.getLocation();
        boolean samePlayer = trackedPlayerId != null && trackedPlayerId == playerId;
        double displacementSquared = samePlayer && trackedPlayerPosition != null
                ? trackedPlayerPosition.distanceSquared(location)
                : 0;

        var motion = player.getMotion();
        double horizontalMotionSquared = motion.x() * motion.x() + motion.z() * motion.z();
        boolean frightening = player.isSprinting()
                || Math.abs(motion.y()) > 0.2
                || horizontalMotionSquared > FEAR_SPEED_SQUARED
                || samePlayer && currentTick > trackedPositionTick
                && displacementSquared > FEAR_DISPLACEMENT_SQUARED;

        if (!samePlayer || trackedPlayerPosition == null) {
            trackedPlayerPosition = new Vector3d();
        }
        trackedPlayerPosition.set(location.x(), location.y(), location.z());
        trackedPlayerId = playerId;
        trackedPositionTick = currentTick;
        return frightening;
    }

    /**
     * Returns whether the held stack contains positive-count raw cod or raw salmon.
     */
    private static boolean isRawFish(org.allaymc.api.item.ItemStack itemStack) {
        return itemStack != null
                && itemStack.getCount() > 0
                && (itemStack.getItemType() == ItemTypes.COD || itemStack.getItemType() == ItemTypes.SALMON);
    }

    /**
     * Returns the configured interval between Cat temptation scans.
     */
    @Override
    public int getPeriod() {
        return PERIOD;
    }
}
