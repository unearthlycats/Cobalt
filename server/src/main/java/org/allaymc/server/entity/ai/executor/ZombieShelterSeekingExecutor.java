package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityUndeadComponent;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.entity.component.EntityUndeadComponentImpl;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * {@code ZombieShelterSeekingExecutor} routes a burning, sunlight-exposed undead entity toward nearby water or shade.
 * It keeps environmental shelter separate from combat targets and look targets, using the existing pathfinding route
 * so a water cell guides movement instead of pulling the entity's gaze away from ordinary attention.
 *
 * <p>
 * Sunlight exposure uses the same direct-sky and brightness predicate as undead ignition. Candidates must provide
 * either water or protection from that predicate, and both require safe standing space for the undead's collision
 * geometry. Search begins only while sunlight is a real ignition threat and the entity is burning; extinguishing or
 * shielding the entity ends the behavior without disturbing the independent look controller.
 *
 * <p>
 * The behavior group retains responsibility for asynchronous A* routing and route publication. The executor treats
 * sustained failure to approach its destination as unreachable, rejects that location temporarily, and delays
 * repeated searches. Shelter interrupts melee only after a reachable-looking candidate is found, so failed searches
 * leave lower-priority behavior available and environmental destinations never replace hostile-entity selection.
 */
public class ZombieShelterSeekingExecutor implements BehaviorExecutor {

    // Search radius and retry limits bound world reads and prevent failed destinations from cycling indefinitely.
    private static final int SHELTER_SEARCH_RADIUS = 6; // block radius
    private static final int MAX_STAGNANT_TICKS = 100; // entity ticks
    private static final int ENVIRONMENT_CHECK_INTERVAL = 20; // entity ticks
    private static final int RETRY_DELAY_TICKS = 100; // entity ticks
    private static final int MAX_REJECTED_SHELTERS = 4; // candidate positions
    private static final double MIN_PROGRESS_SQUARED = 0.0625; // square blocks
    private static final float SHELTER_MOVEMENT_SPEED = 0.1f; // blocks per tick

    /**
     * Rejected shelter block positions for the current sunlight threat.
     */
    private final Vector3i[] rejectedShelters = new Vector3i[MAX_REJECTED_SHELTERS];
    /**
     * Selected stable destination also retained by the route memory.
     */
    private Vector3d shelterTarget;
    /**
     * Number of rejected positions currently stored in {@code rejectedShelters}.
     */
    private int rejectedShelterCount;
    /**
     * Earliest entity tick when another shelter search may start.
     */
    private long retryAfterTick;
    /**
     * Remaining executions before the next sunlight and destination check.
     */
    private int environmentCheckTicks;
    /**
     * Consecutive executions without sufficient progress toward the shelter.
     */
    private int stagnantTicks;
    /**
     * Best squared distance observed during the current route.
     */
    private double bestDistanceSquared;

    /**
     * Selects a nearby shelter only while sunlight is an active, eligible
     * threat and the entity is burning. A successful result caches its
     * destination for {@code onStart}, which lets the behavior selector
     * interrupt lower-priority work only after a candidate exists. Failed
     * searches establish a retry deadline rather than interrupting combat or
     * roaming, and loss of the threat clears rejected positions for a later
     * independent exposure.
     */
    public boolean shouldStart(EntityIntelligent entity) {
        if (!entity.isOnFire() || !hasSunlightThreat(entity)) {
            rejectedShelterCount = 0;
            retryAfterTick = 0;
            shelterTarget = null;
            return false;
        }

        if (entity.getTick() < retryAfterTick) {
            return false;
        }

        if (rejectedShelterCount == MAX_REJECTED_SHELTERS) {
            rejectedShelterCount = 0;
            retryAfterTick = entity.getTick() + RETRY_DELAY_TICKS;
            return false;
        }

        shelterTarget = findNearestShelter(entity);
        if (shelterTarget == null) {
            retryAfterTick = entity.getTick() + RETRY_DELAY_TICKS;
            return false;
        }

        return true;
    }

    /**
     * Installs the cached shelter as a movement destination without changing look or pitch state. The behavior group
     * performs asynchronous pathfinding, while this executor retains the destination reference until it completes or
     * fails; the independent look behavior can continue tracking players.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        entity.setMovementSpeed(SHELTER_MOVEMENT_SPEED);
        EntityControlHelper.setRouteTarget(entity, shelterTarget);
        bestDistanceSquared = entity.getLocation().distanceSquared(shelterTarget);
        stagnantTicks = 0;
        environmentCheckTicks = 0;
    }

    /**
     * Continues toward the current shelter while sunlight remains a threat and
     * the destination stays safe. Sunlight and destination checks run at the
     * configured interval, while distance progress is measured every
     * execution. A changed world position invalidates the shelter, and a route
     * that fails to make sufficient progress for the full timeout is treated
     * as unreachable; either result releases the route and lets the selector
     * resume lower-priority behavior without keeping a stale destination.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        if (shelterTarget == null) {
            return false;
        }

        if (environmentCheckTicks <= 0) {
            if (!hasSunlightThreat(entity)) {
                rejectedShelterCount = 0;
                retryAfterTick = 0;
                return false;
            }
            if (!isValidShelter(entity, shelterTarget)) {
                rejectCurrentShelter();
                retryAfterTick = entity.getTick() + ENVIRONMENT_CHECK_INTERVAL;
                return false;
            }
            environmentCheckTicks = ENVIRONMENT_CHECK_INTERVAL;
        }
        environmentCheckTicks--;

        var distanceSquared = entity.getLocation().distanceSquared(shelterTarget);
        if (bestDistanceSquared - distanceSquared >= MIN_PROGRESS_SQUARED) {
            bestDistanceSquared = distanceSquared;
            stagnantTicks = 0;
        } else {
            stagnantTicks++;
        }

        if (stagnantTicks >= MAX_STAGNANT_TICKS) {
            rejectCurrentShelter();
            retryAfterTick = entity.getTick() + ENVIRONMENT_CHECK_INTERVAL;
            return false;
        }

        return true;
    }

    /**
     * Releases only the shelter route and restores ordinary AI movement speed after completion. Look and pitch remain
     * owned by the independent look controller rather than inheriting the environmental destination.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        clearTargets(entity);
    }

    /**
     * Releases shelter movement when another higher-priority behavior interrupts this executor. The same cleanup
     * removes its route and restores normal movement speed before the new action runs.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        clearTargets(entity);
    }

    /**
     * Finds the nearest safe position within the bounded radius that either contains water or blocks sunlight exposure.
     * Water is accepted even under open sky because it extinguishes the entity; ordinary candidates must pass the
     * shared undead exposure rule. Rejected positions are skipped until the threat ends or the bounded failure set is
     * cleared, and farther candidates are excluded before their world queries once a closer refuge exists.
     */
    private Vector3d findNearestShelter(EntityIntelligent entity) {
        var dimension = entity.getDimension();
        var location = entity.getLocation();
        int originX = (int) Math.floor(location.x());
        int originY = (int) Math.floor(location.y());
        int originZ = (int) Math.floor(location.z());
        double radiusSquared = SHELTER_SEARCH_RADIUS * SHELTER_SEARCH_RADIUS;
        double nearestDistanceSquared = Double.MAX_VALUE;
        Vector3d nearestShelter = null;

        for (int y = originY - 1; y <= originY + 1; y++) {
            for (int x = originX - SHELTER_SEARCH_RADIUS; x <= originX + SHELTER_SEARCH_RADIUS; x++) {
                for (int z = originZ - SHELTER_SEARCH_RADIUS; z <= originZ + SHELTER_SEARCH_RADIUS; z++) {
                    double targetX = x + 0.5;
                    double targetZ = z + 0.5;
                    double dx = targetX - location.x();
                    double dy = y - location.y();
                    double dz = targetZ - location.z();
                    double distanceSquared = dx * dx + dy * dy + dz * dz;
                    if (distanceSquared > radiusSquared ||
                        distanceSquared >= nearestDistanceSquared ||
                        isRejectedShelter(x, y, z) ||
                        !isShelterPosition(entity, dimension, x, y, z, targetX, y, targetZ)) {
                        continue;
                    }

                    nearestDistanceSquared = distanceSquared;
                    nearestShelter = new Vector3d(targetX, y, targetZ);
                }
            }
        }

        return nearestShelter;
    }

    /**
     * Returns whether current sky exposure can continue the sunlight threat.
     * The entity must support sunlight ignition, remain outside water, and
     * occupy a position satisfying the shared exposure predicate; active
     * execution keeps this result independent of short fire-duration changes.
     */
    private boolean hasSunlightThreat(EntityIntelligent entity) {
        if (!(entity instanceof EntityUndeadComponent undead) ||
            !undead.ignitedBySunlight() ||
            entity.isTouchingWater() ||
            entity.isEyesInWater()) {
            return false;
        }

        var location = entity.getLocation();
        return EntityUndeadComponentImpl.isSunlightExposed(
                entity.getDimension(),
                (int) Math.floor(location.x()),
                (int) Math.floor(location.y()),
                (int) Math.floor(location.z())
        );
    }

    /**
     * Returns whether a candidate still provides safe space and either water or protection from direct sunlight. The
     * candidate must remain valid while the asynchronous route is followed, or execution abandons it.
     */
    private boolean isValidShelter(EntityIntelligent entity, Vector3d shelter) {
        var dimension = entity.getDimension();
        int x = (int) Math.floor(shelter.x());
        int y = (int) Math.floor(shelter.y());
        int z = (int) Math.floor(shelter.z());
        return isShelterPosition(entity, dimension, x, y, z, shelter.x(), shelter.y(), shelter.z());
    }

    /**
     * Checks water or shade eligibility together with the entity's safe standing volume.
     */
    private boolean isShelterPosition(
            EntityIntelligent entity,
            Dimension dimension,
            int x,
            int y,
            int z,
            double targetX,
            double targetY,
            double targetZ
    ) {
        var state = dimension.getBlockState(x, y, z);
        boolean isWater = state != null && state.getBlockType().hasBlockTag(BlockTags.WATER);
        return (isWater || !EntityUndeadComponentImpl.isSunlightExposed(dimension, x, y, z))
               && entity.canStandSafely(targetX, targetY, targetZ, dimension);
    }

    /**
     * Returns whether a failed candidate matches one of the block positions
     * rejected during this sunlight threat.
     */
    private boolean isRejectedShelter(int x, int y, int z) {
        for (int i = 0; i < rejectedShelterCount; i++) {
            var rejected = rejectedShelters[i];
            if (rejected.x == x && rejected.y == y && rejected.z == z) {
                return true;
            }
        }
        return false;
    }

    /**
     * Remembers the current destination as failed so a later bounded search
     * selects another candidate instead of repeatedly requesting its route.
     */
    private void rejectCurrentShelter() {
        if (shelterTarget == null || rejectedShelterCount >= MAX_REJECTED_SHELTERS) {
            return;
        }

        rejectedShelters[rejectedShelterCount++] = new Vector3i(
                (int) Math.floor(shelterTarget.x()),
                (int) Math.floor(shelterTarget.y()),
                (int) Math.floor(shelterTarget.z())
        );
    }

    /**
     * Removes shelter movement and resets per-route progress state. Behavior completion and interruption use the same
     * cleanup because neither should leave a stale environmental destination for the next selected action.
     */
    private void clearTargets(EntityIntelligent entity) {
        EntityControlHelper.removeRouteTarget(entity);
        entity.setMovementSpeed(MemoryTypes.MOVEMENT_SPEED.defaultData().get());
        shelterTarget = null;
        environmentCheckTicks = 0;
        stagnantTicks = 0;
    }
}
