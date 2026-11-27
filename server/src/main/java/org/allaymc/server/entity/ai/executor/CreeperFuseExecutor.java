package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.eventbus.event.entity.EntityExplodeEvent;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.explosion.Explosion;
import org.allaymc.api.world.gamerule.GameRule;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.joml.Vector3d;

import java.util.Objects;

/**
 * {@code CreeperFuseExecutor} approaches one valid player, primes a timed fuse at close range, and executes the normal
 * cancellable explosion pipeline when the countdown completes. Fuse progress is shared through AI memory so protocol
 * metadata can present the same server state to all viewers.
 *
 * <p>
 * The executor retains route and look-vector identities while the target moves, and cancels ignition when the selected
 * target changes or leaves the reset radius. The world mob-griefing rule controls block destruction only; explosion
 * events still govern the blast, so protection plugins can cancel damage and entity removal through the existing
 * event path.
 */
public class CreeperFuseExecutor implements BehaviorExecutor {

    /**
     * Fuse countdown duration in entity ticks.
     */
    private static final int FUSE_DURATION_TICKS = 30;
    /**
     * Squared distance at which a Creeper starts its fuse.
     */
    private static final double PRIME_DISTANCE_SQUARED = 2.25;
    /**
     * Squared distance beyond which an active fuse is cancelled.
     */
    private static final double RESET_DISTANCE_SQUARED = 36;
    /**
     * Squared distance at which a target is forgotten.
     */
    private static final double TARGET_RANGE_SQUARED = 16 * 16;
    /**
     * Route destination displacement before requesting a fresh path.
     */
    private static final double ROUTE_REFRESH_DISTANCE_SQUARED = 4;
    /**
     * Delay before a cancelled explosion can be primed again.
     */
    private static final int CANCEL_RETRY_TICKS = 20;

    /**
     * Last target ID used to create the retained route.
     */
    private Long routeTargetId;
    /**
     * Route destination retained until target identity or displacement changes.
     */
    private Vector3d routeTarget;
    /**
     * Target ID associated with the current swelling sequence.
     */
    private Long fuseTargetId;
    /**
     * Mutable look point retained in shared memory while the Creeper owns it.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Whether the current executor instance owns its look target reference.
     */
    private boolean ownsLookTarget;
    /**
     * Retry delay remaining after an explosion event is cancelled.
     */
    private int retryDelayTicks;

    /**
     * Resets local ownership and installs the Creeper's approach speed for this behavior lifecycle.
     */
    @Override
    public void onStart(EntityIntelligent creeper) {
        routeTargetId = null;
        routeTarget = null;
        fuseTargetId = null;
        ownsLookTarget = false;
        creeper.setMovementSpeed(0.24f);
    }

    /**
     * Pursues the sensed survival/adventure player, increments fuse progress only in prime range, and performs a
     * cancellable explosion at completion. Missing, invalid, or changed targets clear the fuse and route; a cancelled
     * explosion disarms the Creeper and installs a bounded retry delay instead of dispatching protection events every
     * tick.
     */
    @Override
    public boolean execute(EntityIntelligent creeper) {
        if (retryDelayTicks > 0) {
            retryDelayTicks--;
            clearRoute(creeper);
            return false;
        }

        var targetId = creeper.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            cancelFuse(creeper);
            clearRoute(creeper);
            return false;
        }
        int currentFuseTicks = creeper.getMemoryStorage().get(MemoryTypes.CREEPER_FUSE_TICKS);
        if (currentFuseTicks > 0 && fuseTargetId != null && !fuseTargetId.equals(targetId)) {
            cancelFuse(creeper);
        }
        var target = creeper.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityPlayer player) || !isValidTarget(creeper, player)) {
            cancelFuse(creeper);
            clearRoute(creeper);
            return false;
        }

        var targetLocation = player.getLocation();
        var creeperLocation = creeper.getLocation();
        double distanceSquared = creeperLocation.distanceSquared(targetLocation);
        if (distanceSquared > TARGET_RANGE_SQUARED) {
            cancelFuse(creeper);
            clearRoute(creeper);
            return false;
        }
        updateLookTarget(creeper, player);

        if (distanceSquared <= PRIME_DISTANCE_SQUARED) {
            clearRoute(creeper);
            int fuseTicks = creeper.getMemoryStorage().get(MemoryTypes.CREEPER_FUSE_TICKS);
            if (fuseTicks == 0) {
                fuseTargetId = targetId;
                creeper.getDimension().addSound(
                        creeperLocation,
                        new CustomSound(SoundNames.MOB_CREEPER_SAY)
                );
                creeper.applyAction(org.allaymc.api.entity.action.SimpleEntityAction.PRIME_CREEPER);
            }
            creeper.getMemoryStorage().put(MemoryTypes.CREEPER_IGNITED, true);
            fuseTicks++;
            creeper.getMemoryStorage().put(MemoryTypes.CREEPER_FUSE_TICKS, fuseTicks);
            creeper.broadcastState();
            if (fuseTicks >= FUSE_DURATION_TICKS) {
                explode(creeper);
                return true;
            }
            return true;
        }

        if (distanceSquared > RESET_DISTANCE_SQUARED
                && creeper.getMemoryStorage().get(MemoryTypes.CREEPER_FUSE_TICKS) != 0) {
            cancelFuse(creeper);
        } else {
            int fuseTicks = creeper.getMemoryStorage().get(MemoryTypes.CREEPER_FUSE_TICKS);
            if (fuseTicks > 0) {
                fuseTicks--;
                if (fuseTicks == 0) {
                    cancelFuse(creeper);
                } else {
                    creeper.getMemoryStorage().put(MemoryTypes.CREEPER_FUSE_TICKS, fuseTicks);
                    creeper.getMemoryStorage().put(MemoryTypes.CREEPER_IGNITED, false);
                    creeper.broadcastState();
                }
            }
        }
        updateRouteTarget(creeper, player, targetId);
        return true;
    }

    /**
     * Clears an owned look target and fuse state when a higher-priority behavior interrupts this executor.
     */
    @Override
    public void onInterrupt(EntityIntelligent creeper) {
        cancelFuse(creeper);
        clearRoute(creeper);
    }

    /**
     * Releases route and look ownership when this executor leaves the behavior group.
     */
    @Override
    public void onStop(EntityIntelligent creeper) {
        cancelFuse(creeper);
        clearRoute(creeper);
        routeTargetId = null;
        routeTarget = null;
    }

    /**
     * Returns whether the player remains alive, targetable, in this dimension, and inside the tracking range.
     */
    private static boolean isValidTarget(EntityIntelligent creeper, EntityPlayer player) {
        var gameMode = player.getGameMode();
        return !player.isDead()
                && player.getDimension() == creeper.getDimension()
                && (gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE)
                && creeper.getLocation().distanceSquared(player.getLocation()) <= TARGET_RANGE_SQUARED;
    }

    /**
     * Mutates the current look vector in place so movement tracking retains shared-memory identity.
     */
    private void updateLookTarget(EntityIntelligent creeper, EntityPlayer player) {
        var location = player.getLocation();
        lookTarget.set(location.x(), location.y() + player.getEyeHeight(), location.z());
        if (!ownsLookTarget || creeper.getLookTarget() != lookTarget) {
            creeper.setLookTarget(lookTarget);
            ownsLookTarget = true;
        }
    }

    /**
     * Requests a route only for a new target or a meaningful displacement from the retained goal.
     */
    private void updateRouteTarget(EntityIntelligent creeper, EntityPlayer player, long targetId) {
        var location = player.getLocation();
        if (routeTarget == null || !Objects.equals(routeTargetId, targetId)
                || routeTarget.distanceSquared(location) >= ROUTE_REFRESH_DISTANCE_SQUARED) {
            if (routeTarget == null) {
                routeTarget = new Vector3d(location.x(), location.y(), location.z());
            } else {
                routeTarget.set(location.x(), location.y(), location.z());
            }
            routeTargetId = targetId;
            EntityControlHelper.setRouteTarget(creeper, routeTarget);
        }
    }

    /**
     * Clears route ownership without discarding the retained player look target.
     */
    private void clearRoute(EntityIntelligent creeper) {
        EntityControlHelper.removeRouteTarget(creeper);
        routeTargetId = null;
        routeTarget = null;
    }

    /**
     * Resets fuse metadata and removes only the look target reference still owned by this executor.
     */
    private void cancelFuse(EntityIntelligent creeper) {
        fuseTargetId = null;
        if (creeper.getMemoryStorage().get(MemoryTypes.CREEPER_FUSE_TICKS) != 0
                || creeper.getMemoryStorage().get(MemoryTypes.CREEPER_IGNITED)) {
            creeper.getMemoryStorage().put(MemoryTypes.CREEPER_FUSE_TICKS, 0);
            creeper.getMemoryStorage().put(MemoryTypes.CREEPER_IGNITED, false);
            creeper.broadcastState();
        }
        if (ownsLookTarget && creeper.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(creeper);
        }
        ownsLookTarget = false;
    }

    /**
     * Runs the ordinary explosion event and game-rule-controlled block destruction, removing the Creeper only after
     * listeners accept the blast. Cancellation retains the mob, disarms it, and delays the next fuse attempt.
     */
    private void explode(EntityIntelligent creeper) {
        var explosion = new Explosion(3.0f, false, 1.0f, new CustomSound(SoundNames.MOB_CREEPER_DEATH));
        explosion.setEntity(creeper);
        explosion.setDestroyBlocks(creeper.getWorld().getWorldData()
                .<Boolean>getGameRuleValue(GameRule.MOB_GRIEFING));
        var event = new EntityExplodeEvent(creeper, explosion);
        if (event.call()) {
            creeper.remove();
            explosion.explode(creeper.getDimension(), creeper.getLocation());
            return;
        }
        cancelFuse(creeper);
        retryDelayTicks = CANCEL_RETRY_TICKS;
    }
}
