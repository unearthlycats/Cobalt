package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.interfaces.EntityProjectile;
import org.allaymc.api.item.type.ItemTypes;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.allaymc.api.math.MathUtils;
import org.joml.Vector3d;

import java.util.Objects;

/**
 * {@code EndermanGazeSensor} detects sustained player gaze and maintains Enderman provocation targets. Bedrock gaze
 * rules require an eligible player, an unobstructed head-directed view, a carved-pumpkin exception, and a continuous
 * observation interval before the sensor changes attack memory.
 *
 * <p>
 * The sensor scans every five entity ticks, uses the Bedrock sample's 64-block gaze and follow ranges, and requires
 * five continuous ticks of gaze before acquisition. A valid target remains selected until it becomes invalid or its
 * 25-second anger window expires; recent damage can independently establish retaliation without using gaze checks.
 *
 * <p>
 * Gaze and anger timers belong to this sensor instance, which is created per Enderman behavior group. A candidate
 * change or failed observation resets only the gaze dwell; the target memory remains the shared input for pursuit and
 * the metadata executor, so target acquisition, combat, and client-visible anger keep one consistent source of state.
 */
public class EndermanGazeSensor implements Sensor {

    /**
     * Maximum gaze-search distance squared in blocks, matching the Bedrock Enderman sample.
     */
    private static final double GAZE_RANGE_SQUARED = 64 * 64;
    /**
     * Maximum retained combat distance squared in blocks, matching the Bedrock follow range.
     */
    private static final double TARGET_RANGE_SQUARED = 64 * 64;
    /**
     * Minimum ray projection needed for a head-region gaze.
     */
    private static final double HEAD_RADIUS_SQUARED = 0.16;
    /**
     * Continuous gaze duration and scan cadence in entity ticks.
     */
    private static final int GAZE_DWELL_TICKS = 5;
    /**
     * Anger duration from the Bedrock sample, converted from seconds to entity ticks.
     */
    private static final long ANGER_DURATION_TICKS = 25 * 20L;
    /**
     * Retaliation window measured in Enderman entity ticks.
     */
    private static final long RETALIATION_TICKS = 20;

    /**
     * Player runtime ID whose uninterrupted gaze is being timed.
     */
    private Long gazeTargetId;
    /**
     * Entity tick when the current player's uninterrupted gaze began.
     */
    private long gazeStartedAtTick = -1;
    /**
     * Anger timing starts for the target whose ID is retained in this field.
     */
    private Long angerTargetId;
    /**
     * Tick when the current target's anger window ends.
     */
    private long angerExpiresAtTick = -1;

    /**
     * Returns the scan cadence used to accumulate the minimum continuous gaze interval.
     */
    @Override
    public int getPeriod() {
        return GAZE_DWELL_TICKS;
    }

    /**
     * Retains a valid, unexpired target before checking retaliation and sustained gaze. A candidate must remain the
     * same eligible player across consecutive scans, and a carved pumpkin prevents gaze acquisition. The sensor writes
     * only {@code ATTACK_TARGET}; the melee executor owns pursuit and attack state, while the metadata executor
     * publishes anger transitions through the sequential behavior-group queue.
     *
     * <p>
     * A valid target is retained for its 25-second anger window even if the player looks away. Invalid or expired
     * targets are cleared before new observations are considered, allowing recent damage or a later qualifying gaze
     * to establish a fresh target without leaving stale provocation in memory.
     */
    @Override
    public void sense(EntityIntelligent enderman) {
        var memory = enderman.getMemoryStorage();
        long currentTick = enderman.getTick();
        var currentTargetId = memory.get(MemoryTypes.ATTACK_TARGET);
        if (currentTargetId != null) {
            var currentTarget = enderman.getDimension().getEntityManager().getEntity(currentTargetId);
            if (isValidCombatTarget(enderman, currentTarget)) {
                if (!Objects.equals(angerTargetId, currentTargetId)) {
                    rememberAnger(currentTargetId, currentTick);
                }
                if (currentTick < angerExpiresAtTick) {
                    gazeTargetId = null;
                    gazeStartedAtTick = -1;
                    return;
                }
            }
            memory.clear(MemoryTypes.ATTACK_TARGET);
            angerTargetId = null;
            angerExpiresAtTick = -1;
            gazeTargetId = null;
            gazeStartedAtTick = -1;
        }

        if (selectRecentAttacker(enderman, currentTick)) {
            gazeTargetId = null;
            gazeStartedAtTick = -1;
            return;
        }

        EntityPlayer nearestGazingPlayer = null;
        double nearestDistanceSquared = GAZE_RANGE_SQUARED;
        for (var player : enderman.getDimension().getPlayers()) {
            var candidate = player.getControlledEntity();
            if (!isEligiblePlayer(candidate)
                    || isWearingCarvedPumpkin(candidate)
                    || !isGazingAt(candidate, enderman)) {
                continue;
            }
            double distanceSquared = enderman.getLocation().distanceSquared(candidate.getLocation());
            if (distanceSquared < nearestDistanceSquared) {
                nearestDistanceSquared = distanceSquared;
                nearestGazingPlayer = candidate;
            }
        }

        if (nearestGazingPlayer != null) {
            long candidateId = nearestGazingPlayer.getRuntimeId();
            if (Objects.equals(gazeTargetId, candidateId)
                    && currentTick - gazeStartedAtTick >= GAZE_DWELL_TICKS) {
                memory.put(MemoryTypes.ATTACK_TARGET, candidateId);
                rememberAnger(candidateId, currentTick);
                enderman.getDimension().addSound(
                        enderman.getLocation(),
                        new CustomSound(SoundNames.MOB_ENDERMEN_STARE)
                );
                gazeTargetId = null;
                gazeStartedAtTick = -1;
            } else if (!Objects.equals(gazeTargetId, candidateId)) {
                gazeTargetId = candidateId;
                gazeStartedAtTick = currentTick;
            }
        } else {
            gazeTargetId = null;
            gazeStartedAtTick = -1;
        }
    }

    /**
     * Keeps a direct attacker as the retaliation target briefly after the damage pipeline accepts its hit. Projectile
     * attacks resolve through their retained shooter; environmental and ownerless sources do not create combat
     * targets, and accepted retaliation starts the same anger window used by gaze acquisition.
     */
    private boolean selectRecentAttacker(EntityIntelligent enderman, long currentTick) {
        var damage = enderman.getLastDamage();
        if (damage == null || currentTick - enderman.getLastDamageTime() > RETALIATION_TICKS) {
            return false;
        }
        Object source = damage.getAttacker();
        Entity attacker = source instanceof EntityProjectile projectile
                ? projectile.getShooter()
                : source instanceof Entity candidate ? candidate : null;
        if (attacker instanceof EntityLiving living && isValidCombatTarget(enderman, living)) {
            enderman.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, living.getRuntimeId());
            rememberAnger(living.getRuntimeId(), currentTick);
            return true;
        }
        return false;
    }

    /**
     * Starts the Bedrock anger interval for the target that has just been acquired or observed in memory.
     */
    private void rememberAnger(long targetId, long currentTick) {
        angerTargetId = targetId;
        angerExpiresAtTick = currentTick + ANGER_DURATION_TICKS;
    }

    /**
     * Rejects absent, dead, distant, self, creative, and spectator combat targets before retaining their IDs.
     */
    private static boolean isValidCombatTarget(EntityIntelligent enderman, Entity target) {
        if (!(target instanceof EntityLiving living) || target == enderman || target.isDead()
                || target.getDimension() != enderman.getDimension()
                || enderman.getLocation().distanceSquared(target.getLocation()) > TARGET_RANGE_SQUARED) {
            return false;
        }
        return !(living instanceof EntityPlayer player)
                || player.getGameMode() == GameMode.SURVIVAL
                || player.getGameMode() == GameMode.ADVENTURE;
    }

    /**
     * Returns whether the player's ray intersects the Enderman head region and blocks leave the view unobstructed.
     * The ray starts at the player's eyes, uses the same yaw and pitch convention as the existing look controller,
     * and must project forward before the closest point can be compared with the head center.
     */
    private static boolean isGazingAt(EntityPlayer player, EntityIntelligent enderman) {
        if (!EntityPerception.hasLineOfSight(player, enderman)) {
            return false;
        }

        var playerLocation = player.getLocation();
        var endermanLocation = enderman.getLocation();
        var eyePosition = new Vector3d(
                playerLocation.x(),
                playerLocation.y() + player.getEyeHeight(),
                playerLocation.z()
        );
        var headCenter = new Vector3d(
                endermanLocation.x(),
                endermanLocation.y() + enderman.getEyeHeight() * 0.9,
                endermanLocation.z()
        );
        var toHead = headCenter.sub(eyePosition, new Vector3d());
        if (toHead.lengthSquared() > GAZE_RANGE_SQUARED) {
            return false;
        }

        var viewDirection = MathUtils.getDirectionVector(playerLocation.yaw(), playerLocation.pitch())
                .normalize(new Vector3d());
        double projection = toHead.dot(viewDirection);
        if (projection <= 0) {
            return false;
        }
        var closestPoint = new Vector3d(viewDirection).mul(projection).add(eyePosition);
        return closestPoint.distanceSquared(headCenter) <= HEAD_RADIUS_SQUARED;
    }

    /**
     * Returns whether the player is alive and in a game mode that may provoke Endermen.
     */
    private static boolean isEligiblePlayer(EntityPlayer player) {
        if (player == null || player.isDead()) {
            return false;
        }
        return player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE;
    }

    /**
     * Returns whether the player's armor container holds a carved pumpkin helmet for gaze eligibility.
     * Players without an armor container are treated as not wearing the exception item, matching the optional inventory
     * contract for entities that do not expose armor slots.
     */
    private static boolean isWearingCarvedPumpkin(EntityPlayer player) {
        if (!player.hasContainer(ContainerTypes.ARMOR)) {
            return false;
        }
        var helmet = player.getContainer(ContainerTypes.ARMOR).getHelmet();
        return helmet != null && helmet.getItemType() == ItemTypes.CARVED_PUMPKIN;
    }
}
