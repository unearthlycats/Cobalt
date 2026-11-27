package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.player.GameMode;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.SplittableRandom;

/**
 * {@code ZombieIdleLookExecutor} supplies ambient head looks and passive player awareness without changing movement.
 * It reads the behavior group's cached player observation, so looking does not introduce another entity scan or pursuit.
 *
 * <p>
 * Each Zombie owns one executor, random stream, and reusable look vector. Ambient glances begin after randomized delays,
 * hold one direction for a bounded duration, and use smaller offsets while roaming. Roaming keeps pitch disabled, so
 * its ambient glances affect horizontal head direction only. The {@code LookController} eases the head back toward
 * body yaw when an owned look ends; navigation and physics continue to control the body and velocity.
 *
 * <p>
 * Survival and adventure players remain continuously tracked for existing combat behavior. Creative players are observed
 * only during scheduled attention windows, including brief glances during roaming; their cached position is refreshed
 * while observed, but no attack or movement memory is written. Retaliation and burning shelter behavior retain look
 * ownership, while the independent core behavior can still make a stationary Zombie notice a nearby player.
 */
public final class ZombieIdleLookExecutor implements BehaviorExecutor {

    // All schedules use entity AI ticks; independently sampled delays and durations keep idle attention intermittent.
    private static final int MIN_INITIAL_LOOK_DELAY_TICKS = 35; // minimum delay before the first idle glance
    private static final int MAX_INITIAL_LOOK_DELAY_TICKS = 90; // maximum delay before the first idle glance
    private static final int MIN_LOOK_INTERVAL_TICKS = 60; // minimum pause between idle glances
    private static final int MAX_LOOK_INTERVAL_TICKS = 140; // maximum pause between idle glances
    private static final int MIN_LOOK_DURATION_TICKS = 12; // shortest held idle glance
    private static final int MAX_LOOK_DURATION_TICKS = 30; // longest held idle glance
    private static final int MIN_PASSIVE_IDLE_LOOK_TICKS = 30; // shortest creative-player observation while stopped
    private static final int MAX_PASSIVE_IDLE_LOOK_TICKS = 60; // longest creative-player observation while stopped
    private static final int MIN_PASSIVE_WALK_LOOK_TICKS = 8; // shortest creative-player glance while roaming
    private static final int MAX_PASSIVE_WALK_LOOK_TICKS = 16; // longest creative-player glance while roaming
    private static final int MIN_PASSIVE_LOOK_DELAY_TICKS = 15; // shortest delay before passive observation
    private static final int MAX_PASSIVE_LOOK_DELAY_TICKS = 45; // longest delay before passive observation
    private static final int MIN_PASSIVE_LOOK_INTERVAL_TICKS = 50; // shortest pause after a passive observation
    private static final int MAX_PASSIVE_LOOK_INTERVAL_TICKS = 120; // longest pause after a passive observation
    private static final double PLAYER_LOOK_RANGE = 40.0; // cached player range in blocks
    // Cached-player range comparisons use squared distance to avoid a square root each AI tick.
    private static final double PLAYER_LOOK_RANGE_SQUARED = PLAYER_LOOK_RANGE * PLAYER_LOOK_RANGE;
    private static final double RANDOM_LOOK_DISTANCE = 4.0; // distance to a generated look point in blocks
    private static final double RANDOM_YAW_RANGE_DEGREES = 65.0; // maximum idle offset from body yaw
    private static final double RANDOM_PITCH_RANGE_DEGREES = 8.0; // maximum idle pitch offset
    private static final double WALKING_YAW_RANGE_DEGREES = 30.0; // maximum roaming glance offset from body yaw
    private static final double WALKING_PITCH_RANGE_DEGREES = 4.0; // maximum roaming glance pitch

    /**
     * {@code random} belongs to this Zombie's executor and is seeded lazily from its runtime ID.
     */
    private SplittableRandom random;
    /**
     * Reusable look point retained in the behavior group's shared memory while this executor owns attention.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Whether a cached eligible player currently supplies live look coordinates.
     */
    private boolean trackingPlayer;
    /**
     * Whether the current player look is a time-limited, non-hostile observation.
     */
    private boolean passivePlayerObservation;
    /**
     * Remaining ticks in the current passive player observation.
     */
    private int passivePlayerLookTicks;
    /**
     * Remaining delay before the next passive player observation may start.
     */
    private int passivePlayerDelayTicks;
    /**
     * Remaining AI ticks before an idle look begins or ends.
     */
    private int lookTicks;
    /**
     * Whether {@code lookTarget} currently belongs to this executor's look action.
     */
    private boolean ownsLookTarget;
    /**
     * Whether a combat or burning behavior currently owns look memory.
     */
    private boolean yieldingLook;

    /**
     * Resets local ownership and schedules the first ambient look for the supplied entity.
     * The executor seeds its independent random stream from the entity runtime ID and does not alter movement memories.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        trackingPlayer = false;
        passivePlayerObservation = false;
        passivePlayerLookTicks = 0;
        passivePlayerDelayTicks = randomInclusive(
                entity, MIN_PASSIVE_LOOK_DELAY_TICKS, MAX_PASSIVE_LOOK_DELAY_TICKS
        );
        ownsLookTarget = false;
        yieldingLook = false;
        lookTicks = randomInclusive(entity, MIN_INITIAL_LOOK_DELAY_TICKS, MAX_INITIAL_LOOK_DELAY_TICKS);
    }

    /**
     * Updates player attention or advances one stateful idle-look schedule without changing navigation.
     * A valid retaliation target or burning state yields look memory to the ordinary behavior that owns it; a cached
     * survival or adventure player is followed continuously, while Creative players receive scheduled passive glances.
     *
     * <p>
     * Without player attention, one randomized direction remains fixed for its full action duration. Other behavior
     * look targets are respected unless the target is also the roaming destination, in which case ambient attention may
     * replace it without affecting movement. Moving glances use smaller angles than stationary glances. When an owned
     * look expires or its player disappears, the executor clears only its own reference so {@code LookController} can
     * smoothly return the head toward body yaw.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        if (hasValidRetaliationTarget(entity) || entity.isOnFire()) {
            releaseLookTarget(entity);
            trackingPlayer = false;
            passivePlayerObservation = false;
            passivePlayerLookTicks = 0;
            if (!yieldingLook) {
                lookTicks = randomInclusive(entity, MIN_LOOK_INTERVAL_TICKS, MAX_LOOK_INTERVAL_TICKS);
                yieldingLook = true;
            }
            return true;
        }
        yieldingLook = false;

        var player = findNearestPlayer(entity);
        if (player != null) {
            if (canBeCombatTarget(player)) {
                passivePlayerObservation = false;
                passivePlayerLookTicks = 0;
                updatePlayerLookTarget(entity, player);
                return true;
            }

            if (passivePlayerObservation) {
                if (passivePlayerLookTicks-- > 0) {
                    updatePlayerLookTarget(entity, player);
                    return true;
                }
                releaseLookTarget(entity);
                trackingPlayer = false;
                passivePlayerObservation = false;
                passivePlayerDelayTicks = randomInclusive(
                        entity, MIN_PASSIVE_LOOK_INTERVAL_TICKS, MAX_PASSIVE_LOOK_INTERVAL_TICKS
                );
            }

            if (passivePlayerDelayTicks > 0) {
                passivePlayerDelayTicks--;
            }
            boolean moving = entity.getMoveTarget() != null;
            boolean walkingGlanceDue = !ownsLookTarget && lookTicks <= 1;
            if (passivePlayerDelayTicks == 0 && (!moving || walkingGlanceDue)) {
                passivePlayerObservation = true;
                passivePlayerLookTicks = randomInclusive(
                        entity,
                        moving ? MIN_PASSIVE_WALK_LOOK_TICKS : MIN_PASSIVE_IDLE_LOOK_TICKS,
                        moving ? MAX_PASSIVE_WALK_LOOK_TICKS : MAX_PASSIVE_IDLE_LOOK_TICKS
                );
                updatePlayerLookTarget(entity, player);
                return true;
            }
        } else if (trackingPlayer) {
            releaseLookTarget(entity);
            trackingPlayer = false;
            passivePlayerObservation = false;
            passivePlayerLookTicks = 0;
            passivePlayerDelayTicks = randomInclusive(
                    entity, MIN_PASSIVE_LOOK_DELAY_TICKS, MAX_PASSIVE_LOOK_DELAY_TICKS
            );
            lookTicks = randomInclusive(entity, MIN_LOOK_INTERVAL_TICKS, MAX_LOOK_INTERVAL_TICKS);
            return true;
        }

        var currentLookTarget = entity.getLookTarget();
        if (currentLookTarget != null
                && currentLookTarget != lookTarget
                && currentLookTarget != entity.getMoveTarget()) {
            releaseLookTarget(entity);
            return true;
        }

        if (ownsLookTarget) {
            if (entity.getLookTarget() != lookTarget) {
                ownsLookTarget = false;
                lookTicks = randomInclusive(entity, MIN_LOOK_INTERVAL_TICKS, MAX_LOOK_INTERVAL_TICKS);
                return true;
            }
            if (--lookTicks <= 0) {
                releaseLookTarget(entity);
                lookTicks = randomInclusive(entity, MIN_LOOK_INTERVAL_TICKS, MAX_LOOK_INTERVAL_TICKS);
            }
            return true;
        }

        if (--lookTicks > 0) {
            return true;
        }

        setRandomLookTarget(entity);
        entity.setLookTarget(lookTarget);
        ownsLookTarget = true;
        lookTicks = entity.getMoveTarget() == null
                ? randomInclusive(entity, MIN_LOOK_DURATION_TICKS, MAX_LOOK_DURATION_TICKS)
                : randomInclusive(entity, MIN_PASSIVE_WALK_LOOK_TICKS, MAX_PASSIVE_WALK_LOOK_TICKS);
        return true;
    }

    /**
     * Releases only this executor's look memory when the core behavior is stopped or interrupted.
     * A different reference indicates that shelter or another behavior has taken ownership and must remain untouched.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        releaseLookTarget(entity);
        trackingPlayer = false;
        passivePlayerObservation = false;
        passivePlayerLookTicks = 0;
    }

    /**
     * Releases only this executor's look memory when the core behavior is interrupted.
     * The group normally keeps core behaviors active, but lifecycle cleanup preserves ownership if the group is replaced.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        onStop(entity);
    }

    /**
     * Resolves the cached nearest player and rejects missing, dead, unsupported-mode, or out-of-range observations.
     * The sensor performs candidate scans at its configured interval; this method checks only the retained runtime ID
     * and current position so player movement remains visible between those scans. Creative players are valid for
     * passive observation but remain ineligible for hostile pursuit.
     */
    private EntityPlayer findNearestPlayer(EntityIntelligent entity) {
        var playerId = entity.getMemoryStorage().get(MemoryTypes.NEAREST_PLAYER);
        if (playerId == null) {
            return null;
        }

        var candidate = entity.getDimension().getEntityManager().getEntity(playerId);
        if (!(candidate instanceof EntityPlayer player) || !player.isAlive()) {
            return null;
        }

        var gameMode = player.getGameMode();
        if (gameMode != GameMode.SURVIVAL && gameMode != GameMode.ADVENTURE && gameMode != GameMode.CREATIVE) {
            return null;
        }
        return entity.getLocation().distanceSquared(player.getLocation()) <= PLAYER_LOOK_RANGE_SQUARED
                ? player
                : null;
    }

    /**
     * Returns whether the player is eligible for hostile pursuit rather than passive ambient observation.
     */
    private boolean canBeCombatTarget(EntityPlayer player) {
        var gameMode = player.getGameMode();
        return gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE;
    }

    /**
     * Refreshes the reusable look point from a player's current eye position without changing movement memories.
     */
    private void updatePlayerLookTarget(EntityIntelligent entity, EntityPlayer player) {
        var location = player.getLocation();
        lookTarget.set(location.x(), location.y() + player.getEyeHeight(), location.z());
        entity.setLookTarget(lookTarget);
        trackingPlayer = true;
        ownsLookTarget = true;
        lookTicks = 0;
    }

    /**
     * Returns whether a living retaliation target currently owns the Zombie's combat attention.
     * The ordinary melee behavior updates its own look memory after core behaviors run, so ambient looking must yield.
     */
    private boolean hasValidRetaliationTarget(EntityIntelligent entity) {
        var targetId = entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            return false;
        }

        Entity target = entity.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving living) || target == entity || !living.isAlive()) {
            return false;
        }
        if (target instanceof EntityPlayer player) {
            var gameMode = player.getGameMode();
            return gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE;
        }
        return true;
    }

    /**
     * Writes one bounded random direction into the reusable target vector. Stationary glances use wider angles, while
     * roaming glances stay closer to the current body direction; both use one sampled point for their full duration.
     * This method runs only when a look action starts, so {@code LookController} follows a stable point rather than
     * per-tick random input. The point changes look memory only and never modifies route destinations or velocity.
     */
    private void setRandomLookTarget(EntityIntelligent entity) {
        var location = entity.getLocation();
        var source = randomFor(entity);
        double yawRange = entity.getMoveTarget() == null
                ? RANDOM_YAW_RANGE_DEGREES
                : WALKING_YAW_RANGE_DEGREES;
        double pitchRange = entity.getMoveTarget() == null
                ? RANDOM_PITCH_RANGE_DEGREES
                : WALKING_PITCH_RANGE_DEGREES;
        double yaw = location.yaw() + source.nextDouble(-yawRange, yawRange);
        // Roaming disables pitch, so do not sample a vertical glance the active controller cannot apply.
        double pitch = entity.isPitchEnabled() ? source.nextDouble(-pitchRange, pitchRange) : 0.0;
        var direction = MathUtils.getDirectionVector(yaw, pitch);
        lookTarget.set(
                location.x() + direction.x() * RANDOM_LOOK_DISTANCE,
                location.y() + entity.getEyeHeight() + direction.y() * RANDOM_LOOK_DISTANCE,
                location.z() + direction.z() * RANDOM_LOOK_DISTANCE
        );
    }

    /**
     * Clears the shared look memory only while it still contains this executor's reusable vector.
     * The identity check prevents cleanup from erasing a shelter or combat destination installed later in the same tick.
     */
    private void releaseLookTarget(EntityIntelligent entity) {
        if (ownsLookTarget && entity.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(entity);
        }
        ownsLookTarget = false;
    }

    /**
     * Returns an integer uniformly selected from the inclusive scheduling bounds using this entity's random stream.
     */
    private int randomInclusive(EntityIntelligent entity, int minimum, int maximum) {
        return randomFor(entity).nextInt(minimum, maximum + 1);
    }

    /**
     * Returns this entity's lazily seeded random stream for independent ambient decisions.
     * Each Zombie has a distinct runtime ID and executor, so look timing and direction do not share a global sequence.
     */
    private SplittableRandom randomFor(EntityIntelligent entity) {
        if (random == null) {
            random = new SplittableRandom(entity.getRuntimeId());
        }
        return random;
    }
}
