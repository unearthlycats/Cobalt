package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.joml.Vector3d;

/**
 * {@code FoxPounceExecutor} pursues only sensor-selected prey and replaces ordinary close-range melee with a bounded
 * leap-and-bite attempt. A pounce uses the entity's normal cancellable motion path and jump event, while route updates
 * remain tied to target identity or meaningful displacement.
 *
 * <p>
 * During flight the executor tracks the live prey position but does not redirect motion every tick. It applies one
 * damage attempt only after the pounce has advanced for at least two ticks and the fox closes to bite range; a miss
 * ends the leap and observes a cooldown before another attempt. This preserves physics and obstacle handling instead
 * of injecting repeated pursuit offsets.
 */
public class FoxPounceExecutor implements BehaviorExecutor {

    /**
     * Distance at which a fox begins its pounce in blocks.
     */
    private static final double POUNCE_DISTANCE_SQUARED = 3.25 * 3.25;
    /**
     * Bite distance squared in blocks.
     */
    private static final double BITE_DISTANCE_SQUARED = 2.25;
    /**
     * Pounce miss timeout in executor ticks.
     */
    private static final int POUNCE_TIMEOUT_TICKS = 8;
    /**
     * Minimum preparation duration before a grounded pounce begins.
     */
    private static final int STALK_DURATION_TICKS = 20;
    /**
     * Cooldown after a completed or missed leap.
     */
    private static final int POUNCE_COOLDOWN_TICKS = 30;
    /**
     * Horizontal leap speed in blocks per tick.
     */
    private static final double POUNCE_HORIZONTAL_SPEED = 0.48;
    /**
     * Upward leap speed in blocks per tick.
     */
    private static final double POUNCE_VERTICAL_SPEED = 0.42;

    /**
     * Retained prey ID whose movement last justified the current route.
     */
    private Long routeTargetId;
    /**
     * Reused route destination for bounded prey tracking.
     */
    private Vector3d routeTarget;
    /**
     * Reused look destination that follows the prey during movement.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Active pounce tick counter, or zero when not leaping.
     */
    private int pounceTicks;
    /**
     * Consecutive ticks spent inside the pounce approach range.
     */
    private int stalkTicks;
    /**
     * Remaining pounce cooldown in executor ticks.
     */
    private int cooldownTicks;

    /**
     * Installs fox movement speed and clears only transient route and flight state.
     */
    @Override
    public void onStart(EntityIntelligent fox) {
        routeTargetId = null;
        routeTarget = null;
        pounceTicks = 0;
        stalkTicks = 0;
        fox.setMovementSpeed(0.16f);
    }

    /**
     * Pursues the current prey, tracks its eyes, and performs a single physics-driven pounce when close enough.
     * Missing or invalid prey clears owned movement and look intent; successful damage emits bite sound and swing
     * feedback, while failed damage or a missed leap still starts the cooldown to prevent repeated jump attempts.
     */
    @Override
    public boolean execute(EntityIntelligent fox) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }
        var targetId = fox.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            clearState(fox);
            return false;
        }
        var target = fox.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving livingTarget)
                || target.isDead()
                || target.getDimension() != fox.getDimension()) {
            clearState(fox);
            return false;
        }

        var targetLocation = target.getLocation();
        var foxLocation = fox.getLocation();
        double distanceSquared = foxLocation.distanceSquared(targetLocation);
        updateLookTarget(fox, targetLocation, target.getEyeHeight());

        if (pounceTicks > 0) {
            setStalking(fox, false);
            pounceTicks++;
            if (distanceSquared <= BITE_DISTANCE_SQUARED && pounceTicks >= 2) {
                bite(fox, livingTarget);
                finishPounce(fox);
                return true;
            }
            if (pounceTicks >= POUNCE_TIMEOUT_TICKS || fox.isOnGround() && pounceTicks > 2) {
                finishPounce(fox);
            }
            return true;
        }

        if (distanceSquared > POUNCE_DISTANCE_SQUARED) {
            stalkTicks = 0;
            setStalking(fox, false);
            updateRoute(fox, targetId, targetLocation);
            return true;
        }

        EntityControlHelper.removeRouteTarget(fox);
        routeTargetId = null;
        routeTarget = null;
        setStalking(fox, true);
        stalkTicks++;
        if (cooldownTicks == 0 && fox.isOnGround() && stalkTicks >= STALK_DURATION_TICKS) {
            startPounce(fox, targetLocation);
        }
        return true;
    }

    /**
     * Releases a stale route or look target without removing the sensor-owned prey memory.
     */
    @Override
    public void onInterrupt(EntityIntelligent fox) {
        clearState(fox);
    }

    /**
     * Releases transient movement and look ownership when prey tracking stops.
     */
    @Override
    public void onStop(EntityIntelligent fox) {
        clearState(fox);
        routeTargetId = null;
        routeTarget = null;
    }

    /**
     * Updates the retained route only after prey identity changes or its saved goal moves two blocks.
     */
    private void updateRoute(EntityIntelligent fox, long targetId, Location3dc location) {
        if (routeTarget == null || routeTargetId == null || routeTargetId != targetId
                || routeTarget.distanceSquared(location) >= 4) {
            if (routeTarget == null) {
                routeTarget = new Vector3d(location.x(), location.y(), location.z());
            } else {
                routeTarget.set(location.x(), location.y(), location.z());
            }
            routeTargetId = targetId;
            EntityControlHelper.setRouteTarget(fox, routeTarget);
        }
    }

    /**
     * Mutates the look vector in place so the look controller tracks moving prey without path recalculation.
     */
    private void updateLookTarget(EntityIntelligent fox, Location3dc location, double eyeHeight) {
        lookTarget.set(location.x(), location.y() + eyeHeight, location.z());
        if (fox.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(fox, lookTarget);
        }
    }

    /**
     * Starts one leap toward the current horizontal prey direction and emits the client jump event only after the
     * cancellable motion setter accepts its velocity. A rejected pounce installs the same cooldown as a missed leap,
     * preventing a cancelled motion event from being dispatched again on every executor tick.
     */
    private void startPounce(EntityIntelligent fox, Location3dc targetLocation) {
        var foxLocation = fox.getLocation();
        double dx = targetLocation.x() - foxLocation.x();
        double dz = targetLocation.z() - foxLocation.z();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-6) {
            dx = 0;
            dz = 1;
            length = 1;
        }
        if (fox.setMotion(new Vector3d(
                dx / length * POUNCE_HORIZONTAL_SPEED,
                POUNCE_VERTICAL_SPEED,
                dz / length * POUNCE_HORIZONTAL_SPEED
        ))) {
            pounceTicks = 1;
            setStalking(fox, false);
            fox.applyAction(SimpleEntityAction.JUMP);
        } else {
            cooldownTicks = POUNCE_COOLDOWN_TICKS;
        }
    }

    /**
     * Attempts ordinary living-entity damage and plays bite feedback only when the target accepts it.
     */
    private void bite(EntityIntelligent fox, EntityLiving target) {
        if (target.attack(DamageContainer.entityAttack(fox, 3.0f))) {
            fox.applyAction(SimpleEntityAction.SWING_ARM);
            fox.getDimension().addSound(fox.getLocation(), new CustomSound(SoundNames.MOB_FOX_BITE));
        }
    }

    /**
     * Ends the current leap and installs a cooldown before another bite attempt.
     */
    private void finishPounce(EntityIntelligent fox) {
        pounceTicks = 0;
        stalkTicks = 0;
        cooldownTicks = POUNCE_COOLDOWN_TICKS;
        setStalking(fox, false);
        EntityControlHelper.removeRouteTarget(fox);
        routeTargetId = null;
        routeTarget = null;
    }

    /**
     * Clears route and removes only the look vector still owned by this executor.
     */
    private void clearState(EntityIntelligent fox) {
        EntityControlHelper.removeRouteTarget(fox);
        setStalking(fox, false);
        if (fox.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(fox);
        }
        pounceTicks = 0;
        stalkTicks = 0;
    }

    /**
     * Changes the Fox stalking memory and queues metadata publication only when the state changes.
     */
    private void setStalking(EntityIntelligent fox, boolean stalking) {
        var memory = fox.getMemoryStorage();
        if (memory.get(MemoryTypes.FOX_STALKING) == stalking) {
            return;
        }
        memory.put(MemoryTypes.FOX_STALKING, stalking);
        fox.getBehaviorGroup().addSyncedAction(fox::broadcastState);
    }
}
