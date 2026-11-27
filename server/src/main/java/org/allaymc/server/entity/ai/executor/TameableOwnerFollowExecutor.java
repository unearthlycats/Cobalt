package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.server.entity.ai.position.SafeTeleportPositionFinder;
import org.allaymc.server.entity.component.animal.TameableAnimalData;
import org.joml.Vector3d;

import java.util.SplittableRandom;

/**
 * {@code TameableOwnerFollowExecutor} follows the online owner selected by {@code TameableOwnerSensor} while preserving
 * route retention and the owner's live look position. Wolves and Cats stop at a short following distance and can use a
 * validated same-dimension teleport when they fall far behind.
 *
 * <p>
 * Navigation requests change only when the owner identity changes or moves four blocks from the retained destination.
 * Teleport attempts are spaced by forty entity ticks and use {@code SafeTeleportPositionFinder}; a missing safe landing
 * leaves normal path-following active rather than placing the animal inside blocks or fluids.
 */
public class TameableOwnerFollowExecutor implements BehaviorExecutor {

    /**
     * Stop-following squared distance in blocks.
     */
    private static final double STOP_DISTANCE_SQUARED = 9;
    /**
     * Distance squared at which a safe teleport may be attempted.
     */
    private static final double TELEPORT_DISTANCE_SQUARED = 144;
    /**
     * Teleport attempt spacing in entity ticks.
     */
    private static final long TELEPORT_INTERVAL_TICKS = 40;
    /**
     * Owner movement squared displacement that refreshes the route.
     */
    private static final double ROUTE_REFRESH_DISTANCE_SQUARED = 16;

    /**
     * Retained owner ID associated with the current route goal.
     */
    private Long routeOwnerId;
    /**
     * Reused owner route destination.
     */
    private Vector3d routeTarget;
    /**
     * Reused look target that tracks the owner's eye position.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Random stream seeded once for bounded safe-landing selection.
     */
    private SplittableRandom random;
    /**
     * Last entity tick on which a teleport search ran.
     */
    private long lastTeleportTick = Long.MIN_VALUE;

    /**
     * Initializes per-entity search state and installs the companion's following speed.
     */
    @Override
    public void onStart(EntityIntelligent animal) {
        routeOwnerId = null;
        routeTarget = null;
        random = new SplittableRandom(animal.getRuntimeId());
        animal.setMovementSpeed(0.18f);
    }

    /**
     * Resolves the sensed owner, stops nearby, or follows through retained navigation with occasional validated
     * teleportation. A sit command ends following immediately even when the owner sensor has not refreshed its cached
     * runtime ID; missing or invalid owner IDs also clear transient route and look state.
     *
     * <p>
     * Sitting clears {@code OWNER_TARGET} and the movement route before returning, so scheduler completion cannot leave
     * the walking controller following a stale owner goal. The sensor remains responsible for repopulating owner
     * memory after the animal stands and needs to follow again.
     */
    @Override
    public boolean execute(EntityIntelligent animal) {
        if (TameableAnimalData.isSitting(animal)) {
            animal.getMemoryStorage().put(MemoryTypes.OWNER_TARGET, null);
            clearState(animal);
            return false;
        }
        var ownerId = animal.getMemoryStorage().get(MemoryTypes.OWNER_TARGET);
        if (ownerId == null) {
            clearState(animal);
            return false;
        }
        var ownerEntity = animal.getDimension().getEntityManager().getEntity(ownerId);
        if (!(ownerEntity instanceof EntityPlayer owner)
                || owner.isDead()
                || owner.getDimension() != animal.getDimension()) {
            clearState(animal);
            return false;
        }

        var ownerLocation = owner.getLocation();
        double distanceSquared = animal.getLocation().distanceSquared(ownerLocation);
        updateLookTarget(animal, ownerLocation, owner.getEyeHeight());
        if (distanceSquared <= STOP_DISTANCE_SQUARED) {
            EntityControlHelper.removeRouteTarget(animal);
            routeOwnerId = null;
            routeTarget = null;
            return false;
        }
        if (distanceSquared >= TELEPORT_DISTANCE_SQUARED
                && (lastTeleportTick == Long.MIN_VALUE
                || animal.getTick() - lastTeleportTick >= TELEPORT_INTERVAL_TICKS)) {
            lastTeleportTick = animal.getTick();
            var destination = SafeTeleportPositionFinder.findNearby(animal, ownerLocation, 2, 4, random);
            if (destination != null && animal.teleport(destination)) {
                EntityControlHelper.removeRouteTarget(animal);
                routeOwnerId = null;
                routeTarget = null;
                return true;
            }
        }
        updateRoute(animal, ownerId, ownerLocation);
        return true;
    }

    /**
     * Releases route and look state if higher-priority behavior interrupts following.
     */
    @Override
    public void onInterrupt(EntityIntelligent animal) {
        clearState(animal);
    }

    /**
     * Clears transient route data after following completes.
     */
    @Override
    public void onStop(EntityIntelligent animal) {
        clearState(animal);
        routeOwnerId = null;
        routeTarget = null;
        random = null;
    }

    /**
     * Refreshes the route only for an owner change or meaningful owner displacement.
     */
    private void updateRoute(EntityIntelligent animal, long ownerId, Location3dc location) {
        if (routeTarget == null || routeOwnerId == null || routeOwnerId != ownerId
                || routeTarget.distanceSquared(location) >= ROUTE_REFRESH_DISTANCE_SQUARED) {
            if (routeTarget == null) {
                routeTarget = new Vector3d(location.x(), location.y(), location.z());
            } else {
                routeTarget.set(location.x(), location.y(), location.z());
            }
            routeOwnerId = ownerId;
            EntityControlHelper.setRouteTarget(animal, routeTarget);
        }
    }

    /**
     * Mutates the retained look vector so companion observation follows the owner's current position.
     */
    private void updateLookTarget(EntityIntelligent animal, Location3dc location, double eyeHeight) {
        lookTarget.set(location.x(), location.y() + eyeHeight, location.z());
        if (animal.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(animal, lookTarget);
        }
    }

    /**
     * Clears route and removes only the look vector still owned by this executor.
     */
    private void clearState(EntityIntelligent animal) {
        EntityControlHelper.removeRouteTarget(animal);
        if (animal.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(animal);
        }
    }
}
