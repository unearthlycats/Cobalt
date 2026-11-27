package org.allaymc.server.entity.ai.sensor;

import org.allaymc.api.entity.Entity;
import org.joml.Vector3d;

/**
 * {@code EntityPerception} provides small shared perception checks for AI
 * sensors and behaviors. It keeps block-based visibility out of individual
 * sensors so target selection consistently accounts for the same physical
 * obstacles without adding entity-wide spatial scans.
 */
public final class EntityPerception {

    /**
     * {@code RAY_STEP} limits line-of-sight samples to one quarter block.
     * Smaller samples detect thin geometry while avoiding an expensive
     * per-axis search at the maximum practical mob range.
     */
    protected static final double RAY_STEP = 0.25;

    /**
     * Prevents instantiation of the static perception utility.
     */
    private EntityPerception() {
    }

    /**
     * Returns whether a straight eye-to-eye segment has no collidable block.
     * The method samples in front of both endpoints so observing and target
     * entities inside partial geometry do not obscure every adjacent sample.
     *
     * @param observer entity performing the observation
     * @param target entity being observed
     * @return whether the intervening blocks permit line of sight
     */
    public static boolean hasLineOfSight(Entity observer, Entity target) {
        var observerLocation = observer.getLocation();
        var targetLocation = target.getLocation();
        var from = new Vector3d(
                observerLocation.x(),
                observerLocation.y() + observer.getEyeHeight(),
                observerLocation.z()
        );
        var to = new Vector3d(
                targetLocation.x(),
                targetLocation.y() + target.getEyeHeight(),
                targetLocation.z()
        );

        var delta = to.sub(from, new Vector3d());
        double distance = delta.length();
        if (distance <= RAY_STEP) {
            return true;
        }

        int steps = (int) Math.ceil(distance / RAY_STEP);
        for (int i = 1; i < steps; i++) {
            double factor = (double) i / steps;
            int blockX = (int) Math.floor(from.x + delta.x * factor);
            int blockY = (int) Math.floor(from.y + delta.y * factor);
            int blockZ = (int) Math.floor(from.z + delta.z * factor);
            var blockState = observer.getDimension().getBlockState(blockX, blockY, blockZ);
            if (blockState != null && blockState.getBlockStateData().hasCollision()) {
                return false;
            }
        }
        return true;
    }
}
