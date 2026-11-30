package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.biome.BiomeData;
import org.allaymc.api.world.biome.BiomeType;
import org.allaymc.api.world.World;
import org.allaymc.api.world.WorldData;
import org.allaymc.api.world.gamerule.GameRule;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code SnowGolemTrailExecutorTest} verifies temperature, mob-griefing, support, occupancy, and cadence rules.
 * The trail must remain independent of combat and must leave existing or unsupported terrain unchanged.
 */
@ExtendWith(AllayTestExtension.class)
class SnowGolemTrailExecutorTest {

    /**
     * A moving grounded golem in a cold biome leaves one supported snow layer immediately, then respects the
     * twenty-tick attempt interval instead of writing on every AI tick.
     */
    @Test
    void movingGolemLeavesPacedSnowInColdBiome() {
        var golem = mock(EntityIntelligent.class);
        var dimension = mock(Dimension.class);
        var coldBiomeType = coldBiome();
        when(golem.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(golem.getDimension()).thenReturn(dimension);
        allowMobGriefing(dimension, true);
        when(golem.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(golem.isOnGround()).thenReturn(true);
        when(dimension.getBiome(0, 64, 0)).thenReturn(coldBiomeType);
        when(dimension.getBlockState(0, 64, 0)).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.DIRT.getDefaultState());

        var executor = new SnowGolemTrailExecutor();
        executor.onStart(golem);
        executor.execute(golem);
        for (int tick = 0; tick < 20; tick++) {
            executor.execute(golem);
        }

        verify(dimension, times(1)).setBlockState(0, 64, 0, BlockTypes.SNOW_LAYER.getDefaultState());
    }

    /**
     * Idle and warm-biome golems produce no trail even when the feet block and support would otherwise allow snow.
     * This prevents combat-independent execution from turning into passive terrain replacement.
     */
    @Test
    void idleAndWarmGolemsDoNotLeaveSnow() {
        var idleGolem = mock(EntityIntelligent.class);
        var warmGolem = mock(EntityIntelligent.class);
        var idleDimension = mock(Dimension.class);
        var warmDimension = mock(Dimension.class);
        var warmBiomeType = warmBiome();
        when(idleGolem.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, idleDimension));
        when(idleGolem.getDimension()).thenReturn(idleDimension);
        when(idleGolem.getMotion()).thenReturn(new Vector3d());
        when(idleGolem.isOnGround()).thenReturn(true);
        when(warmGolem.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, warmDimension));
        when(warmGolem.getDimension()).thenReturn(warmDimension);
        allowMobGriefing(warmDimension, true);
        when(warmGolem.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(warmGolem.isOnGround()).thenReturn(true);
        when(warmDimension.getBiome(0, 64, 0)).thenReturn(warmBiomeType);
        when(warmDimension.getBlockState(0, 64, 0)).thenReturn(BlockTypes.AIR.getDefaultState());
        when(warmDimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.DIRT.getDefaultState());

        var executor = new SnowGolemTrailExecutor();
        executor.onStart(idleGolem);
        executor.execute(idleGolem);
        executor.onStart(warmGolem);
        executor.execute(warmGolem);

        verify(idleDimension, never()).setBlockState(0, 64, 0, BlockTypes.SNOW_LAYER.getDefaultState());
        verify(warmDimension, never()).setBlockState(0, 64, 0, BlockTypes.SNOW_LAYER.getDefaultState());
    }

    /**
     * Rejects partial support without writing a snow layer. A cold biome and moving entity cannot bypass the full upper-face requirement.
     */
    @Test
    void doesNotPlaceSnowWithoutSupport() {
        var golem = mock(EntityIntelligent.class);
        var dimension = mock(Dimension.class);
        var coldBiomeType = coldBiome();
        when(golem.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(golem.getDimension()).thenReturn(dimension);
        when(golem.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(golem.isOnGround()).thenReturn(true);
        when(dimension.getBiome(0, 64, 0)).thenReturn(coldBiomeType);
        when(dimension.getBlockState(0, 64, 0)).thenReturn(BlockTypes.AIR.getDefaultState());
        allowMobGriefing(dimension, true);
        when(dimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.SNOW_LAYER.getDefaultState());

        var executor = new SnowGolemTrailExecutor();
        executor.onStart(golem);
        executor.execute(golem);

        verify(dimension, never()).setBlockState(0, 64, 0, BlockTypes.SNOW_LAYER.getDefaultState());
    }

    /**
     * Rejects trail formation when {@code MOB_GRIEFING} is disabled even if climate and terrain permit placement.
     * The environmental core behavior must honor the same world modification rule as other mob block changes.
     */
    @Test
    void mobGriefingDisabledPreventsSnowPlacement() {
        var golem = mock(EntityIntelligent.class);
        var dimension = mock(Dimension.class);
        var coldBiomeType = coldBiome();
        when(golem.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(golem.getDimension()).thenReturn(dimension);
        when(golem.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(golem.isOnGround()).thenReturn(true);
        allowMobGriefing(dimension, false);
        when(dimension.getBiome(0, 64, 0)).thenReturn(coldBiomeType);
        when(dimension.getBlockState(0, 64, 0)).thenReturn(BlockTypes.AIR.getDefaultState());
        when(dimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.DIRT.getDefaultState());

        var executor = new SnowGolemTrailExecutor();
        executor.onStart(golem);
        executor.execute(golem);

        verify(dimension, never()).setBlockState(0, 64, 0, BlockTypes.SNOW_LAYER.getDefaultState());
    }

    /**
     * Leaves occupied blocks unchanged rather than treating a failed write as completed placement.
     * This prevents the terrain behavior from replacing player-built blocks under the golem.
     */
    @Test
    void occupiedFeetBlockIsNotReplaced() {
        var golem = mock(EntityIntelligent.class);
        var dimension = mock(Dimension.class);
        var coldBiomeType = coldBiome();
        when(golem.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, dimension));
        when(golem.getDimension()).thenReturn(dimension);
        when(golem.getMotion()).thenReturn(new Vector3d(0.1, 0, 0));
        when(golem.isOnGround()).thenReturn(true);
        allowMobGriefing(dimension, true);
        when(dimension.getBiome(0, 64, 0)).thenReturn(coldBiomeType);
        when(dimension.getBlockState(0, 64, 0)).thenReturn(BlockTypes.OAK_WOOD.getDefaultState());
        when(dimension.getBlockState(0, 63, 0)).thenReturn(BlockTypes.DIRT.getDefaultState());

        var executor = new SnowGolemTrailExecutor();
        executor.onStart(golem);
        executor.execute(golem);

        verify(dimension, never()).setBlockState(0, 64, 0, BlockTypes.SNOW_LAYER.getDefaultState());
    }

    /**
     * Creates biome metadata with a cold temperature suitable for trail placement.
     */
    private static BiomeType coldBiome() {
        var data = BiomeData.builder().temperature(-0.7f).tags(java.util.List.of()).build();
        var biome = mock(BiomeType.class);
        when(biome.getBiomeData()).thenReturn(data);
        return biome;
    }

    /**
     * Creates biome metadata above the snow-temperature threshold.
     */
    private static BiomeType warmBiome() {
        var data = BiomeData.builder().temperature(1.2f).tags(java.util.List.of()).build();
        var biome = mock(BiomeType.class);
        when(biome.getBiomeData()).thenReturn(data);
        return biome;
    }

    /**
     * Configures the world's game-rule lookup used before the dimension accepts any trail placement.
     */
    private static void allowMobGriefing(Dimension dimension, boolean enabled) {
        var world = mock(World.class);
        var worldData = mock(WorldData.class);
        when(dimension.getWorld()).thenReturn(world);
        when(world.getWorldData()).thenReturn(worldData);
        when(worldData.<Boolean>getGameRuleValue(GameRule.MOB_GRIEFING)).thenReturn(enabled);
    }
}
