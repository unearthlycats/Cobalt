package org.allaymc.server.entity.ai.position;

import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.math.location.Location3dc;

import java.util.Objects;
import java.util.random.RandomGenerator;

/**
 * {@code SafeTeleportPositionFinder} searches for nearby ground positions that an intelligent entity can occupy
 * without intersecting world geometry. Teleporting companions and hostile mobs must not choose arbitrary coordinates,
 * because a valid-looking point can place an entity inside blocks, over a drop, or in a damaging fluid.
 *
 * <p>
 * Each candidate uses a bounded horizontal radius and a small set of nearby floor heights. The support block must
 * collide and must not be water or lava, then {@code EntityPhysicsComponent.canStandSafely} checks the entity's full
 * collision shape at the candidate. A failed search returns {@code null}; callers retain control of the entity's
 * current position rather than falling back to an unchecked teleport.
 */
public final class SafeTeleportPositionFinder {

    /**
     * Candidate floor offsets cover the current level and one block above or below it.
     */
    private static final int[] FLOOR_OFFSETS = {0, 1, -1};

    /**
     * Prevents construction of the stateless safe-teleport search utility.
     */
    private SafeTeleportPositionFinder() {
    }

    /**
     * Returns one safe position around {@code center}, or {@code null} when the bounded search finds none.
     * Horizontal distance is sampled between the supplied radii, with equal radii selecting that exact distance;
     * vertical candidates use nearby full-block support in the entity's current dimension. Callers must treat
     * {@code null} as a failed search and must not issue an unvalidated fallback teleport.
     *
     * @throws NullPointerException if an entity, center, or random source is {@code null}
     * @throws IllegalArgumentException if the radii are negative, reversed, or non-finite
     */
    public static Location3d findNearby(
            EntityIntelligent entity,
            Location3dc center,
            double minimumRadius,
            double maximumRadius,
            RandomGenerator random
    ) {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(center, "center");
        Objects.requireNonNull(random, "random");
        if (!Double.isFinite(minimumRadius) || !Double.isFinite(maximumRadius)
                || minimumRadius < 0 || maximumRadius < minimumRadius) {
            throw new IllegalArgumentException("Teleport search radii must be finite and ordered");
        }

        var dimension = entity.getDimension();
        if (center.dimension() != dimension) {
            throw new IllegalArgumentException("Teleport search center must use the entity's current dimension");
        }
        int baseY = (int) Math.floor(center.y());
        for (int attempt = 0; attempt < 24; attempt++) {
            double angle = random.nextDouble(0, Math.PI * 2);
            double radius = minimumRadius == maximumRadius
                    ? minimumRadius
                    : random.nextDouble(minimumRadius, maximumRadius);
            double x = center.x() + Math.cos(angle) * radius;
            double z = center.z() + Math.sin(angle) * radius;
            for (int floorOffset : FLOOR_OFFSETS) {
                double feetY = baseY + floorOffset + 1;
                int supportY = (int) Math.floor(feetY) - 1;
                int blockX = (int) Math.floor(x);
                int blockZ = (int) Math.floor(z);
                var support = dimension.getBlockState(blockX, supportY, blockZ);
                if (support == null || !support.getBlockStateData().hasCollision()) {
                    continue;
                }
                var supportType = support.getBlockType();
                if (supportType.hasBlockTag(BlockTags.WATER) || supportType.hasBlockTag(BlockTags.LAVA)) {
                    continue;
                }
                if (containsHazardousFluid(entity, dimension, x, feetY, z)) {
                    continue;
                }
                if (entity.canStandSafely(x, feetY, z, dimension)) {
                    return new Location3d(x, feetY, z, dimension);
                }
            }
        }
        return null;
    }

    /**
     * Rejects any water or lava block intersecting the entity's candidate body box before the physics safety query.
     */
    private static boolean containsHazardousFluid(EntityIntelligent entity, org.allaymc.api.world.Dimension dimension,
                                                   double x, double feetY, double z) {
        var baseAABB = entity.getBaseAABB();
        int minX = (int) Math.floor(x + baseAABB.minX());
        int maxX = (int) Math.floor(x + baseAABB.maxX() - 1.0E-6);
        int minY = (int) Math.floor(feetY + baseAABB.minY());
        int maxY = (int) Math.floor(feetY + baseAABB.maxY() - 1.0E-6);
        int minZ = (int) Math.floor(z + baseAABB.minZ());
        int maxZ = (int) Math.floor(z + baseAABB.maxZ() - 1.0E-6);
        for (int blockX = minX; blockX <= maxX; blockX++) {
            for (int blockY = minY; blockY <= maxY; blockY++) {
                for (int blockZ = minZ; blockZ <= maxZ; blockZ++) {
                    var state = dimension.getBlockState(blockX, blockY, blockZ);
                    if (state == null) {
                        continue;
                    }
                    var type = state.getBlockType();
                    if (type.hasBlockTag(BlockTags.WATER) || type.hasBlockTag(BlockTags.LAVA)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
