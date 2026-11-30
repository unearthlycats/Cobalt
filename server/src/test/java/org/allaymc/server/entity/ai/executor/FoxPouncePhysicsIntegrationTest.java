package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.type.BlockState;
import org.allaymc.api.block.type.BlockTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.EntityState;
import org.allaymc.api.entity.component.EntityPhysicsComponent.LiquidState;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.World;
import org.allaymc.api.world.WorldData;
import org.allaymc.api.world.dimension.DimensionTypes;
import org.allaymc.api.world.gamerule.GameRule;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.server.entity.ai.behaviorgroup.BehaviorGroupImpl;
import org.allaymc.server.entity.component.EntityBaseComponentImpl;
import org.allaymc.server.entity.component.EntityPhysicsComponentImpl;
import org.allaymc.server.entity.component.FoxPouncePhysicsComponentImpl;
import org.allaymc.server.entity.impl.EntityImpl;
import org.allaymc.testutils.AllayTestExtension;
import org.joml.Vector3dc;
import org.joml.primitives.AABBdc;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code FoxPouncePhysicsIntegrationTest} runs the registered Fox through its actual physics component and movement
 * controllers. It protects the intended five-block arc, descent, landing, and controller preservation of vertical
 * velocity rather than merely checking the executor's launch request.
 */
@ExtendWith(AllayTestExtension.class)
class FoxPouncePhysicsIntegrationTest {

    /**
     * Applies real Fox damage to a living Chicken, advances the Chicken through its attack cooldown, and then moves
     * the surviving prey away. Repeated melee and route resumption must both use the same selected target.
     */
    @Test
    void closeMeleeDamagesAndRepeatsBeforePursuingMovedChicken() {
        var dimension = dimensionWithFloor();
        var entityManager = mock(EntityManager.class);
        when(dimension.getEntityManager()).thenReturn(entityManager);

        EntityIntelligent fox = (EntityIntelligent) EntityTypes.FOX.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(0, 64, 0).build()
        );
        var chicken = EntityTypes.CHICKEN.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(0.4, 64, 0).build()
        );
        var livingChicken = (EntityLiving) chicken;
        markAlive(fox);
        markAlive(chicken);
        livingChicken.setMaxHealth(100);
        livingChicken.setHealth(100);
        when(entityManager.getEntity(chicken.getRuntimeId())).thenReturn(chicken);
        when(entityManager.getEntities()).thenReturn(Map.of());
        fox.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, chicken.getRuntimeId());

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 3; tick++) {
            assertTrue(executor.execute(fox));
            if (tick < 2) {
                assertTrue(fox.getMemoryStorage().get(MemoryTypes.FOX_STALKING));
                assertFalse(fox.getMemoryStorage().get(MemoryTypes.FOX_INTERESTED),
                        "Melee preparation must not enable the pounce-only head tilt");
            }
        }
        assertEquals(97, livingChicken.getHealth(), 0.001,
                "The first prepared melee bite must enter the Chicken's real damage pipeline");
        assertFalse(fox.getMemoryStorage().get(MemoryTypes.FOX_STALKING));
        assertFalse(fox.getMemoryStorage().get(MemoryTypes.FOX_INTERESTED));

        var chickenBase = ((EntityImpl) chicken).getComponent(EntityBaseComponentImpl.class);
        for (long tick = 1; tick <= 20; tick++) {
            chickenBase.tick(tick);
            assertTrue(executor.execute(fox));
        }
        assertEquals(94, livingChicken.getHealth(), 0.001,
                "A surviving Chicken must take another hit after the melee cooldown");
        assertFalse(chicken.isDead());

        assertTrue(chicken.trySetLocation(new Location3d(4, 64, 0, dimension)));
        assertTrue(executor.execute(fox));
        assertNotNull(fox.getMoveTarget(), "The Fox must resume routing when prey leaves melee reach");
        assertFalse(fox.hasMoveDirection(), "The new route remains asynchronous until the behavior group resolves it");
    }

    /**
     * Simulates the server's AI-controller-physics order after pounce preparation. The Fox must rise about five
     * blocks, move toward prey, descend under gravity, and land on the mock world's solid floor.
     */
    @Test
    void pounceFollowsFiveBlockPhysicsArcAndLands() {
        var dimension = dimensionWithFloor();
        var entityManager = mock(EntityManager.class);
        when(dimension.getEntityManager()).thenReturn(entityManager);

        EntityIntelligent fox = (EntityIntelligent) EntityTypes.FOX.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(0, 64, 0).build()
        );
        markAlive(fox);
        var livingFox = (EntityLiving) fox;
        livingFox.setHealth(10);
        var chicken = EntityTypes.CHICKEN.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(2.75, 64, 0).build()
        );
        when(entityManager.getEntity(chicken.getRuntimeId())).thenReturn(chicken);
        when(entityManager.getEntities()).thenReturn(Map.of());
        fox.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, chicken.getRuntimeId());

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 19; tick++) {
            assertTrue(executor.execute(fox));
        }
        assertTrue(fox.getMemoryStorage().get(MemoryTypes.FOX_STALKING));
        assertTrue(fox.getMemoryStorage().get(MemoryTypes.FOX_INTERESTED));
        assertTrue(executor.execute(fox));
        assertFalse(fox.getMemoryStorage().get(MemoryTypes.FOX_STALKING));
        assertTrue(fox.getMemoryStorage().get(MemoryTypes.FOX_INTERESTED));

        var physics = ((EntityImpl) fox).getComponent(FoxPouncePhysicsComponentImpl.class);
        assertNotNull(physics, "The registered Fox must use pounce-aware physics");
        var group = (BehaviorGroupImpl) fox.getBehaviorGroup();
        double startX = fox.getLocation().x();
        double startY = fox.getLocation().y();
        double peakY = startY;
        int peakTick = 0;
        int landingTick = -1;
        boolean leftGround = false;

        for (int tick = 0; tick < 50; tick++) {
            if (tick > 0) {
                assertTrue(executor.execute(fox));
            }

            var velocityBeforeControllers = physics.getMotion().y();
            for (var controller : group.getControllers()) {
                controller.control(fox);
            }
            assertEquals(velocityBeforeControllers, physics.getMotion().y(), 1.0E-9);

            double verticalVelocityBeforePhysics = physics.getMotion().y();
            physics.applyMotion();
            physics.setMotion(physics.updateMotion(LiquidState.NONE));
            physics.afterApplyMotion();
            double currentY = fox.getLocation().y();
            if (currentY > peakY) {
                peakY = currentY;
                peakTick = tick;
            }
            leftGround |= !fox.isOnGround();
            if (leftGround && fox.isOnGround()) {
                landingTick = tick;
                break;
            }
        }

        assertTrue(leftGround, "The Fox must leave the ground after launch");
        assertTrue(peakY - startY >= 4.7 && peakY - startY <= 5.5,
                "The Fox's measured apex must remain close to the requested five blocks");
        assertTrue(peakTick > 0 && landingTick > peakTick,
                "The trajectory must rise to an apex before descending to its landing");
        assertTrue(fox.getLocation().x() > startX + 2.5,
                "The Fox must retain useful forward motion toward the nearby chicken");
        assertTrue(fox.isOnGround(), "The Fox must land on the simulated solid floor");
        assertEquals(startY, fox.getLocation().y(), 0.01,
                "Landing collision must return the Fox to its starting floor height");
        assertEquals(10, livingFox.getHealth(), 0.001,
                "The Fox must not take fall damage from its own pounce landing");
        assertEquals(0, physics.getFallDistance(), 0.001,
                "Pounce landing must clear the descent accumulated by ordinary physics");
        physics.onFall(5);
        assertEquals(8, livingFox.getHealth(), 0.001,
                "A later ordinary five-block fall must still deal fall damage");
        assertFalse(fox.hasMoveDirection(), "Pounce route ownership must remain cleared during flight");
        assertTrue(fox.getMemoryStorage().get(MemoryTypes.FOX_INTERESTED),
                "Native pounce animation selection must remain enabled through actual flight");
        executor.execute(fox);
        executor.execute(fox);
        assertFalse(fox.getMemoryStorage().get(MemoryTypes.FOX_INTERESTED),
                "Landing recovery must clear the interested pose");
    }

    /**
     * Runs one registered pounce through physics with a living Chicken at the landing point. Contact must apply the
     * reduced pounce-only damage once, while later grounded melee remains a separate behavior state.
     */
    @Test
    void pounceDamageIsSingleAndLandingMeleeRemainsIndependent() {
        var dimension = dimensionWithFloor();
        var entityManager = mock(EntityManager.class);
        when(dimension.getEntityManager()).thenReturn(entityManager);

        EntityIntelligent fox = (EntityIntelligent) EntityTypes.FOX.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(0, 64, 0).build()
        );
        var chicken = EntityTypes.CHICKEN.createEntity(
                EntityInitInfo.builder().dimension(dimension).pos(3.25, 64, 0).build()
        );
        var livingChicken = (EntityLiving) chicken;
        markAlive(fox);
        markAlive(chicken);
        livingChicken.setMaxHealth(100);
        livingChicken.setHealth(100);
        when(entityManager.getEntity(chicken.getRuntimeId())).thenReturn(chicken);
        when(entityManager.getEntities()).thenReturn(Map.of());
        fox.getMemoryStorage().put(MemoryTypes.ATTACK_TARGET, chicken.getRuntimeId());

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 20; tick++) {
            assertTrue(executor.execute(fox));
        }

        var physics = ((EntityImpl) fox).getComponent(EntityPhysicsComponentImpl.class);
        var group = (BehaviorGroupImpl) fox.getBehaviorGroup();
        boolean pounceContactObserved = false;
        double closestTargetDistanceSquared = Double.MAX_VALUE;
        int closestTargetTick = -1;
        for (int tick = 0; tick < 30; tick++) {
            if (tick > 0) {
                executor.execute(fox);
            }
            for (var controller : group.getControllers()) {
                controller.control(fox);
            }
            physics.applyMotion();
            physics.setMotion(physics.updateMotion(LiquidState.NONE));
            physics.afterApplyMotion();
            double targetDistanceSquared = fox.getLocation().distanceSquared(chicken.getLocation());
            if (targetDistanceSquared < closestTargetDistanceSquared) {
                closestTargetDistanceSquared = targetDistanceSquared;
                closestTargetTick = tick;
            }
            if (!pounceContactObserved && livingChicken.getHealth() < 100) {
                assertEquals(99, livingChicken.getHealth(), 0.001,
                        "The first confirmed pounce contact must subtract exactly one health point");
                pounceContactObserved = true;
            }
            if (tick > 0 && fox.isOnGround()) {
                break;
            }
        }

        assertTrue(fox.isOnGround(), "The pounce must finish by landing through ordinary physics");
        assertTrue(pounceContactObserved,
                "The airborne pounce must confirm contact; closest center distance squared was "
                        + closestTargetDistanceSquared + " at tick " + closestTargetTick
                        + " with Fox at " + fox.getLocation() + " and prey at " + chicken.getLocation());
        assertEquals(99, livingChicken.getHealth(), 0.001,
                "One confirmed pounce contact must subtract exactly one health point");
        assertTrue(chicken.trySetLocation(new Location3d(
                fox.getLocation().x() + 0.4,
                fox.getLocation().y(),
                fox.getLocation().z(),
                dimension
        )), "The surviving prey remains beside the Fox after landing");
        var chickenBase = ((EntityImpl) chicken).getComponent(EntityBaseComponentImpl.class);
        for (long tick = 1; tick <= 12; tick++) {
            chickenBase.tick(tick);
            executor.execute(fox);
            for (var controller : group.getControllers()) {
                controller.control(fox);
            }
            physics.applyMotion();
            physics.setMotion(physics.updateMotion(LiquidState.NONE));
            physics.afterApplyMotion();
        }
        assertEquals(96, livingChicken.getHealth(), 0.001,
                "Landing recovery must select an independent three-point melee bite when prey remains close");
    }

    /**
     * Creates an overworld-like dimension mock with air above a solid floor at Y=63. Physics block queries return
     * only shapes intersecting their requested swept bounds, matching the collision solver's expected array layout.
     */
    private static Dimension dimensionWithFloor() {
        var dimension = mock(Dimension.class);
        var worldData = mock(WorldData.class);
        var world = mock(World.class);
        var stone = BlockTypes.STONE.getDefaultState();
        var air = BlockTypes.AIR.getDefaultState();
        when(worldData.<Boolean>getGameRuleValue(GameRule.FIRE_DAMAGE)).thenReturn(true);
        when(world.getWorldData()).thenReturn(worldData);
        when(dimension.getWorld()).thenReturn(world);
        when(dimension.getDimensionType()).thenReturn(DimensionTypes.OVERWORLD);
        when(dimension.getBlockState(anyInt(), anyInt(), anyInt()))
                .thenAnswer(invocation -> invocation.<Integer>getArgument(1) == 63 ? stone : air);
        when(dimension.getBlockState(anyDouble(), anyDouble(), anyDouble()))
                .thenAnswer(invocation -> Math.floor(invocation.<Double>getArgument(1)) == 63 ? stone : air);
        when(dimension.getBlockState(any(Vector3dc.class)))
                .thenAnswer(invocation -> Math.floor(invocation.<Vector3dc>getArgument(0).y()) == 63 ? stone : air);
        when(dimension.getBlockState(any(Vector3dc.class), anyInt()))
                .thenAnswer(invocation -> Math.floor(invocation.<Vector3dc>getArgument(0).y()) == 63 ? stone : air);
        when(dimension.getCollidingBlockStates(any(AABBdc.class)))
                .thenAnswer(invocation -> collidingFloorStates(invocation.getArgument(0), stone));
        return dimension;
    }

    /**
     * Advances a newly composed entity through the lifecycle states required for real damage processing.
     */
    private static void markAlive(Entity entity) {
        var base = ((EntityImpl) entity).getComponent(EntityBaseComponentImpl.class);
        assertTrue(base.setState(EntityState.SPAWNED_LATER));
        assertTrue(base.setState(EntityState.ALIVE));
    }

    /**
     * Returns the region-indexed collision array required by {@code EntityPhysicsComponentImpl}, or null when the
     * swept bounds do not intersect the floor. The extra lower row matches {@code Dimension.getCollidingBlockStates}.
     */
    private static BlockState[][][] collidingFloorStates(AABBdc bounds, BlockState stone) {
        int minX = (int) Math.floor(bounds.minX());
        int minY = (int) Math.floor(bounds.minY()) - 1;
        int minZ = (int) Math.floor(bounds.minZ());
        int maxX = (int) Math.ceil(bounds.maxX());
        int maxY = (int) Math.ceil(bounds.maxY());
        int maxZ = (int) Math.ceil(bounds.maxZ());
        var states = new BlockState[maxX - minX][maxY - minY][maxZ - minZ];
        boolean collisionFound = false;

        for (int x = minX; x < maxX; x++) {
            for (int y = minY; y < maxY; y++) {
                for (int z = minZ; z < maxZ; z++) {
                    if (y != 63
                            || !stone.getBlockStateData().collisionShape()
                            .translate(x, y, z)
                            .intersectsAABB(bounds)) {
                        continue;
                    }
                    states[x - minX][y - minY][z - minZ] = stone;
                    collisionFound = true;
                }
            }
        }
        return collisionFound ? states : null;
    }
}
