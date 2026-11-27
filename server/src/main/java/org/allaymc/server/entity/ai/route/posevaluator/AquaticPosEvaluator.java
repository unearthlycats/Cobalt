package org.allaymc.server.entity.ai.route.posevaluator;

import org.allaymc.api.block.data.BlockTags;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.joml.Vector3dc;

/**
 * {@code AquaticPosEvaluator} accepts spatial cells occupied by water for
 * swimming navigation. It keeps aquatic A* destinations away from solid
 * geometry, lava, and dry cells while allowing species-specific physics to
 * handle buoyancy and vertical movement.
 */
public class AquaticPosEvaluator implements SpacePosEvaluator {

    /**
     * Returns whether the containing block is water and the space is suitable
     * for an aquatic entity. Solid collision is rejected by the space finder
     * before this evaluator receives the candidate.
     *
     * @param entity aquatic entity requesting the candidate
     * @param pos candidate block-center position
     * @return whether the candidate cell remains in water
     */
    @Override
    public boolean evaluate(EntityIntelligent entity, Vector3dc pos) {
        int x = (int) Math.floor(pos.x());
        int y = (int) Math.floor(pos.y());
        int z = (int) Math.floor(pos.z());
        var state = entity.getDimension().getBlockState(x, y, z);
        return state != null
                && state.getBlockType().hasBlockTag(BlockTags.WATER)
                && !state.getBlockType().hasBlockTag(BlockTags.LAVA);
    }
}
