package org.allaymc.server.block.component;

import org.allaymc.api.block.dto.Block;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;

/**
 * {@code SnowGolemCreationHelper} validates and creates the vanilla
 * two-snow-and-pumpkin structure after a block placement has completed.
 * It only accepts a carved or lit pumpkin as the head above two vertically
 * stacked snow blocks, and removes exactly the three structure blocks before
 * spawning one Snow Golem at the lower snow block center.
 *
 * <p>
 * The helper does not create Iron Golems or accept crossed T-arm structures.
 * Missing dimension, unsupported pumpkin, or a later placement failure leaves
 * the world unchanged except for the independently accepted pumpkin write that
 * triggered the post-placement check.
 */
public final class SnowGolemCreationHelper {

    /**
     * Prevents construction of this stateless structure utility.
     */
    private SnowGolemCreationHelper() {
    }

    /**
     * Tests whether the just-placed pumpkin completes the Snow Golem
     * structure and queues one entity creation and block removal.
     *
     * @param block outgoing/placement block snapshot used for the new head position
     */
    public static void tryCreate(Block block) {
        if (block == null || block.getDimension() == null) {
            return;
        }
        var head = block.getPosition();
        var dimension = block.getDimension();
        int x = head.x();
        int y = head.y();
        int z = head.z();
        var headState = dimension.getBlockState(x, y, z);
        if (headState == null
                || headState.getBlockType() != BlockTypes.CARVED_PUMPKIN
                && headState.getBlockType() != BlockTypes.LIT_PUMPKIN) {
            return;
        }
        var upperSnow = dimension.getBlockState(x, y - 1, z);
        var lowerSnow = dimension.getBlockState(x, y - 2, z);
        if (upperSnow == null || lowerSnow == null
                || upperSnow.getBlockType() != BlockTypes.SNOW
                || lowerSnow.getBlockType() != BlockTypes.SNOW) {
            return;
        }

        dimension.setBlockState(x, y, z, BlockTypes.AIR.getDefaultState());
        dimension.setBlockState(x, y - 1, z, BlockTypes.AIR.getDefaultState());
        dimension.setBlockState(x, y - 2, z, BlockTypes.AIR.getDefaultState());
        var entity = EntityTypes.SNOW_GOLEM.createEntity(
                EntityInitInfo.builder()
                        .dimension(dimension)
                        .pos(x + 0.5, y - 2.0, z + 0.5)
                        .build()
        );
        dimension.getEntityManager().addEntity(entity);
    }
}
