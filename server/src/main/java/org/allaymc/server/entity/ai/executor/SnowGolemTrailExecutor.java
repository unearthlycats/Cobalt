package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockFace;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.world.biome.BiomeType;
import org.allaymc.api.world.gamerule.GameRule;

/**
 * {@code SnowGolemTrailExecutor} leaves paced snow layers beneath a moving Snow Golem in a cold biome. Its independent
 * core-behavior registration keeps trail production active when the combat target sensor has no result.
 *
 * <p>
 * Each attempt requires ground contact, meaningful horizontal motion, enabled {@code MOB_GRIEFING}, a biome
 * temperature that permits snow, air at the golem's feet, and a full upper support face. The executor checks these
 * conditions together before using the event-aware, client-updating block write, then waits through the interval
 * whether placement succeeds or fails. The timer prevents idle trails and bounds retries after unsuitable surfaces or
 * cancelled writes.
 */
public class SnowGolemTrailExecutor implements BehaviorExecutor {

    /**
     * Minimum horizontal motion squared that counts as walking rather than idle drift.
     */
    private static final double MIN_HORIZONTAL_MOTION_SQUARED = 0.0004;
    /**
     * Minimum ticks between snow-layer placement attempts.
     */
    private static final int TRAIL_INTERVAL_TICKS = 20;
    /**
     * Maximum biome temperature at which this executor attempts snow placement.
     */
    private static final float MAX_TRAIL_TEMPERATURE = 0.8f;

    /**
     * Remaining entity ticks before another placement attempt is allowed.
     */
    private int ticksUntilNextTrail;
    /**
     * Starts with placement ready so the first valid walking tick can leave a trail immediately.
     */
    @Override
    public void onStart(EntityIntelligent golem) {
        ticksUntilNextTrail = 0;
    }

    /**
     * Runs independently of combat and places snow only when the golem is grounded, moving, and in a cold biome.
     *
     * <p>
     * The attempt timer counts down on behavior ticks and remains ready while the golem is stationary; movement
     * therefore triggers the next attempt without producing snow during idle periods. A failed support, occupancy, or
     * climate check still receives the interval, preventing invalid surfaces from causing per-tick world queries.
     *
     * <p>
     * This behavior does not claim movement or look controls and never changes the golem's route. It returns
     * {@code true} throughout the entity lifetime so its environmental side effect remains active without a combat
     * target.
     */
    @Override
    public boolean execute(EntityIntelligent golem) {
        if (ticksUntilNextTrail > 0) {
            ticksUntilNextTrail--;
            return true;
        }

        var motion = golem.getMotion();
        double horizontalMotionSquared = motion.x() * motion.x() + motion.z() * motion.z();
        if (!golem.isOnGround() || horizontalMotionSquared < MIN_HORIZONTAL_MOTION_SQUARED) {
            return true;
        }

        tryPlaceSnow(golem);
        ticksUntilNextTrail = TRAIL_INTERVAL_TICKS;
        return true;
    }

    /**
     * Checks mob-griefing permission, biome temperature, foot occupancy, and full-face support before publishing one
     * snow layer through the event-aware, client-updating dimension operation. The caller paces later attempts even
     * after cancellation or invalid terrain, while an occupied feet block avoids repeated writes without remembering a
     * false success.
     *
     * <p>
     * The golem's floored position selects both the biome and destination block, while the block below supplies
     * support. The destination must be air and the support must expose a full upper face; otherwise the executor
     * leaves existing blocks untouched and can retry after the next interval.
     *
     * <p>
     * This ordering validates the complete placement condition before calling {@code setBlockState}, preventing a
     * trail attempt from replacing occupied terrain or creating unsupported snow.
     */
    private void tryPlaceSnow(EntityIntelligent golem) {
        var location = golem.getLocation();
        int x = (int) Math.floor(location.x());
        int y = (int) Math.floor(location.y());
        int z = (int) Math.floor(location.z());
        var dimension = golem.getDimension();
        if (!dimension.getWorld().getWorldData().<Boolean>getGameRuleValue(GameRule.MOB_GRIEFING)) {
            return;
        }

        BiomeType biome = dimension.getBiome(x, y, z);
        if (!isColdBiome(biome)) {
            return;
        }

        var current = dimension.getBlockState(x, y, z);
        var below = dimension.getBlockState(x, y - 1, z);
        if (current != null
                && current.getBlockType() == BlockTypes.AIR
                && below != null
                && below.getBlockStateData().collisionShape().isFull(BlockFace.UP)) {
            dimension.setBlockState(x, y, z, BlockTypes.SNOW_LAYER.getDefaultState());
        }
    }

    /**
     * Returns whether biome temperature permits a persistent snow layer.
     */
    private static boolean isColdBiome(BiomeType biome) {
        if (biome == null) {
            return false;
        }
        return biome.getBiomeData().temperature() <= MAX_TRAIL_TEMPERATURE;
    }
}
