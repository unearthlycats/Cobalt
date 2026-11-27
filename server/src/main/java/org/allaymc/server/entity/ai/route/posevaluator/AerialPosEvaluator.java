package org.allaymc.server.entity.ai.route.posevaluator;

import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3dc;

/**
 * {@code AerialPosEvaluator} rejects lava and leaves ordinary open-air
 * navigation to the 3D space finder and entity-specific height bounds.
 * It prevents flying entities from routing through damaging fluid cells while
 * retaining support for roofed, cave, and open-sky destinations.
 */
public class AerialPosEvaluator implements SpacePosEvaluator {

    /**
     * Returns whether an open candidate cell is safe for aerial routing.
     * Collision data is checked by {@code SpaceAStarRouteFinder}; this method
     * additionally rejects lava but does not invent a ground or water surface.
     *
     * @param entity flying entity requesting the candidate
     * @param pos candidate block-center position
     * @return whether aerial movement may use the candidate
     */
    @Override
    public boolean evaluate(EntityIntelligent entity, Vector3dc pos) {
        int x = (int) Math.floor(pos.x());
        int y = (int) Math.floor(pos.y());
        int z = (int) Math.floor(pos.z());
        var state = entity.getDimension().getBlockState(x, y, z);
        return state != null
                && !state.getBlockType().hasBlockTag(BlockTags.LAVA);
    }
}
