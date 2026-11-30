package org.allaymc.server.block.component;

import org.allaymc.api.block.dto.Block;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.Dimension;

/**
 * {@code IronGolemCreationHelper} validates and consumes the vanilla iron-block T structure beneath a carved or lit
 * pumpkin, then queues one Iron Golem. The pumpkin post-placement callback supplies the head position for this check.
 *
 * <p>
 * The helper accepts either horizontal arm orientation, but requires the center column and both arms to use iron
 * blocks at their exact structure positions. It validates the complete arrangement before changing blocks, so an
 * incomplete pattern cannot consume materials. After validation, it constructs the entity, clears all five blocks,
 * and only then adds the golem to the dimension's manager.
 */
public final class IronGolemCreationHelper {

    /**
     * Prevents construction of this stateless structure validator.
     */
    private IronGolemCreationHelper() {
    }

    /**
     * Creates an Iron Golem when the placed head completes a valid horizontal T structure. A null argument or any
     * mismatched position leaves blocks and entity membership unchanged.
     *
     * <p>
     * Both arm orientations require a vertical iron column and two same-level arms before entity construction starts.
     * The entity is constructed before the five structure blocks are cleared, and it is added to the entity manager
     * only after those writes, so a construction failure cannot consume the player's materials.
     *
     * @param block placement snapshot whose position contains the new pumpkin head
     */
    public static void tryCreate(Block block) {
        if (block == null || block.getDimension() == null) {
            return;
        }

        var head = block.getPosition();
        Dimension dimension = block.getDimension();
        int x = head.x();
        int y = head.y();
        int z = head.z();
        var headState = dimension.getBlockState(x, y, z);
        if (headState == null
                || headState.getBlockType() != BlockTypes.CARVED_PUMPKIN
                && headState.getBlockType() != BlockTypes.LIT_PUMPKIN
                || !isIronBlock(dimension, x, y - 1, z)
                || !isIronBlock(dimension, x, y - 2, z)) {
            return;
        }

        int armX = 0;
        int armZ = 0;
        boolean foundOrientation = false;
        for (int orientation = 0; orientation < 2; orientation++) {
            int offsetX = orientation == 0 ? 1 : 0;
            int offsetZ = orientation == 0 ? 0 : 1;
            if (isIronBlock(dimension, x - offsetX, y - 1, z - offsetZ)
                    && isIronBlock(dimension, x + offsetX, y - 1, z + offsetZ)) {
                armX = offsetX;
                armZ = offsetZ;
                foundOrientation = true;
                break;
            }
        }
        if (!foundOrientation) {
            return;
        }

        var golem = EntityTypes.IRON_GOLEM.createEntity(
                EntityInitInfo.builder()
                        .dimension(dimension)
                        .pos(x + 0.5, y - 2.0, z + 0.5)
                        .build()
        );
        var air = BlockTypes.AIR.getDefaultState();
        dimension.setBlockState(x, y, z, air);
        dimension.setBlockState(x, y - 1, z, air);
        dimension.setBlockState(x, y - 2, z, air);
        dimension.setBlockState(x - armX, y - 1, z - armZ, air);
        dimension.setBlockState(x + armX, y - 1, z + armZ, air);
        dimension.getEntityManager().addEntity(golem);
    }

    /**
     * Returns whether the supplied position currently contains an iron block.
     */
    private static boolean isIronBlock(Dimension dimension, int x, int y, int z) {
        var state = dimension.getBlockState(x, y, z);
        return state != null && state.getBlockType() == BlockTypes.IRON_BLOCK;
    }
}
