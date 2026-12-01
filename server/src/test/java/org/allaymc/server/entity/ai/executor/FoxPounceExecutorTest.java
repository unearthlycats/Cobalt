package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.block.data.BlockStateData;
import org.allaymc.api.block.dto.Block;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityItem;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.item.ItemStack;
import org.allaymc.api.item.data.ItemTags;
import org.allaymc.api.item.type.ItemType;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.world.Dimension;
import org.allaymc.api.world.manager.EntityManager;
import org.allaymc.api.world.sound.Sound;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code FoxPounceExecutorTest} verifies fox hunting state transitions through the executor's public behavior
 * contract. It covers the stalking approach, accepted and rejected pounces, miss recovery, and food-stack ownership.
 */
class FoxPounceExecutorTest {

    /**
     * Prey inside pounce range but outside melee reach starts a grounded leap through the normal motion path. The jump
     * must not emit the sniff sound, which belongs to sniffing rather than leaping.
     */
    @Test
    void pounceDoesNotEmitSniffSound() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(fox.isOnGround()).thenReturn(true);
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(2.5, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false, true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 21; tick++) {
            assertTrue(executor.execute(fox));
        }

        verify(fox).setMotion(any());
        verify(dimension, never()).addSound(any(Vector3dc.class), any(Sound.class));
    }

    /**
     * Prey inside stalking range receives a slower route and the synchronized stalking state before pounce range.
     * This protects the deliberate creep phase instead of allowing full-speed pursuit until the leap.
     */
    @Test
    void approachesNearbyPreyAtStalkingSpeed() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(4, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        executor.execute(fox);

        verify(fox).setMovementSpeed(0.06f);
        verify(fox).setMoveTarget(any(Vector3dc.class));
        verify(memory).put(MemoryTypes.FOX_STALKING, true);
    }

    /**
     * Faces prey just across the signed boundary by a two-degree body turn. This protects the shared packet path from
     * encoding the Fox's short negative-Z adjustment as an almost complete revolution.
     */
    @Test
    void negativeZPounceFacingKeepsBodyYawContinuous() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, 0, 179, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(0.05585, 0, -3.2, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);

        assertTrue(executor.execute(fox));

        var locationCaptor = forClass(Location3dc.class);
        verify(fox).trySetLocation(locationCaptor.capture());
        assertEquals(181.0, locationCaptor.getValue().yaw(), 0.001);
        assertEquals(2.0, locationCaptor.getValue().yaw() - 179.0, 0.001);
    }

    /**
     * Adjacent prey uses ordinary melee damage repeatedly after the attack cooldown and never receives a pounce
     * velocity request. This protects the close-range path from being replaced by delayed leap behavior.
     */
    @Test
    void closePreyUsesRepeatedMeleeWithoutPouncing() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(0.4, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(target.attack(any())).thenReturn(true);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);
        when(manager.getEntities()).thenReturn(Map.of());

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 43; tick++) {
            assertTrue(executor.execute(fox));
        }

        verify(target, times(3)).attack(any());
        verify(fox, never()).setMotion(any());
        verify(fox, never()).setMoveTarget(any(Vector3dc.class));
    }

    /**
     * A close target that leaves melee reach becomes a route destination on the next executor tick. The Fox must
     * resume pursuit instead of remaining in the melee state or holding position for the old attack cooldown.
     */
    @Test
    void pursuingResumesWhenPreyMovesOutOfMeleeRange() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(0.4, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));

        verify(target).attack(any());
        when(target.getLocation()).thenReturn(new Location3d(4, 0, 0, dimension));
        assertTrue(executor.execute(fox));
        verify(fox).setMoveTarget(any(Vector3dc.class));
    }

    /**
     * An accepted close-range melee bite consumes one item from a multi-item food stack and publishes its remainder.
     * The item entity must remain live so later pickup can use the unconsumed items.
     */
    @Test
    void closeMeleeConsumesOneFoodFromStack() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var foodItem = mock(EntityItem.class);
        var foodStack = mock(ItemStack.class);
        var foodType = mock(ItemType.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(fox.isOnGround()).thenReturn(true);
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(0.4, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(target.attack(any())).thenReturn(true);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false, true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);
        when(manager.getEntities()).thenReturn(Map.of(200L, foodItem));
        when(foodItem.isDead()).thenReturn(false);
        when(foodItem.getDimension()).thenReturn(dimension);
        when(foodItem.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));
        when(foodItem.getItemStack()).thenReturn(foodStack);
        when(foodStack.getCount()).thenReturn(3);
        when(foodStack.getItemType()).thenReturn(foodType);
        when(foodType.hasItemTag(ItemTags.IS_FOOD)).thenReturn(true);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));

        verify(target, times(1)).attack(any());
        verify(foodStack).setCount(2);
        verify(foodItem).broadcastState();
        verify(foodItem, never()).remove();
        verify(foodItem, never()).setItemStack(null);
    }

    /**
     * A close-range bite that eats the final item clears its owning item entity before removal. This prevents a
     * consumed drop from being picked up or serialized again while the world processes entity removal.
     */
    @Test
    void closeMeleeRemovesEmptyFoodEntity() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var foodItem = mock(EntityItem.class);
        var foodStack = mock(ItemStack.class);
        var foodType = mock(ItemType.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(fox.isOnGround()).thenReturn(true);
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(0.4, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(target.attack(any())).thenReturn(true);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false, true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);
        when(manager.getEntities()).thenReturn(Map.of(200L, foodItem));
        when(foodItem.isDead()).thenReturn(false);
        when(foodItem.getDimension()).thenReturn(dimension);
        when(foodItem.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));
        when(foodItem.getItemStack()).thenReturn(foodStack);
        when(foodStack.getCount()).thenReturn(1);
        when(foodStack.getItemType()).thenReturn(foodType);
        when(foodType.hasItemTag(ItemTags.IS_FOOD)).thenReturn(true);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));

        verify(foodItem).setItemStack(null);
        verify(foodItem).remove();
        verify(foodItem, never()).broadcastState();
    }

    /**
     * A pounce that misses its bite range stays airborne until physics reports landing, then observes cooldown. The
     * Fox must not reset its motion or damage the target repeatedly while recovering from the miss.
     */
    @Test
    void missedPounceRecoversWithoutRepeatedLaunch() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(fox.isOnGround()).thenReturn(true);
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(3, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_STALKING)).thenReturn(false, true);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 40; tick++) {
            executor.execute(fox);
        }

        verify(fox, times(1)).setMotion(any());
        verify(target, never()).attack(any());
    }

    /**
     * Simulates physics ticks for a stationary target near pounce range and verifies the solved arc reaches its box.
     * This guards against launch-tick ground friction shortening the Fox's travel below the predicted landing point.
     */
    @Test
    void stationaryPreyAtOuterPounceRangeIsReachedOnDescent() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        var location = new AtomicReference<>(new Location3d(0, 0, 0, dimension));
        var onGround = new AtomicBoolean(true);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenAnswer(invocation -> location.get());
        when(fox.isOnGround()).thenAnswer(invocation -> onGround.get());
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(3.2, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(target.attack(any())).thenReturn(true);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 20; tick++) {
            assertTrue(executor.execute(fox));
        }

        var motionCaptor = forClass(Vector3dc.class);
        verify(fox).setMotion(motionCaptor.capture());
        var motion = new Vector3d(motionCaptor.getValue());
        double x = 0;
        double y = 0;
        double z = 0;
        boolean wasOnGround = true;
        for (int tick = 0; tick < 40; tick++) {
            x += motion.x;
            y += motion.y;
            z += motion.z;
            boolean landed = y <= 0;
            if (landed) {
                y = 0;
            }
            location.set(new Location3d(x, y, z, dimension));
            double horizontalRetention = wasOnGround ? 0.6 * (1.0 - 0.09) : 1.0 - 0.02;
            motion.set(
                    motion.x * horizontalRetention,
                    (motion.y - 0.08) * (1.0 - 0.02),
                    motion.z * horizontalRetention
            );
            onGround.set(landed);
            assertTrue(executor.execute(fox));
            if (landed) {
                break;
            }
            wasOnGround = false;
        }

        verify(target, times(1)).attack(any());
    }

    /**
     * Removing prey memory during flight must not stop the pounce or let navigation resume before landing.
     * Launch-target ownership also prevents a later sensor result from redirecting the same airborne hit.
     */
    @Test
    void movedPreyDoesNotInterruptAirbornePhysicsOrTakeMissDamage() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(fox.isOnGround()).thenReturn(true);
        when(fox.setMotion(any())).thenReturn(true);
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(2.5, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(memory.get(MemoryTypes.FOX_FOOD_TARGET)).thenReturn(null);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 21; tick++) {
            assertTrue(executor.execute(fox));
        }
        verify(fox).setMotion(any());

        when(fox.isOnGround()).thenReturn(false);
        when(target.getLocation()).thenReturn(new Location3d(8, 0, 0, dimension));
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(null);
        assertTrue(executor.execute(fox));
        assertTrue(executor.execute(fox));
        verify(memory, never()).clear(MemoryTypes.ATTACK_TARGET);
        verify(fox, never()).setMoveTarget(any(Vector3dc.class));
        verify(target, never()).attack(any());
        verify(fox, times(1)).setMotion(any());
    }

    /**
     * A target whose centers are within the old radius but whose boxes remain apart must be approached before any
     * melee hit. This protects the reach check from reverting to approximate center distance.
     */
    @Test
    void targetOutsideBoundingBoxReachIsApproachedInsteadOfHit() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(1.75, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        assertTrue(executor.execute(fox));

        verify(target, never()).attack(any());
        verify(fox, never()).setMotion(any());
        verify(fox).setMoveTarget(any(Vector3dc.class));
    }

    /**
     * A prey box within the Fox's direct bite reach must enter melee instead of being stalked for a pounce.
     * The test uses a separated pair of boxes, so the decision cannot rely on center overlap.
     */
    @Test
    void preyInsideDirectBoundingBoxReachUsesMelee() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(1, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(target.attack(any())).thenReturn(true);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);
        when(manager.getEntities()).thenReturn(Map.of());

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 3; tick++) {
            assertTrue(executor.execute(fox));
        }

        verify(target).attack(any());
        verify(fox, never()).setMotion(any());
        verify(fox, never()).setMoveTarget(any(Vector3dc.class));
    }

    /**
     * A Fox approaches a food target, then consumes exactly one unit when it reaches the pickup radius.
     * The remaining stack stays in its entity and the food behavior ends for ambient AI to resume.
     */
    @Test
    void foragesAndConsumesOneFoodUnit() {
        var fox = mock(EntityIntelligent.class);
        var food = mock(EntityItem.class);
        var stack = mock(ItemStack.class);
        var type = mock(ItemType.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(null);
        when(memory.get(MemoryTypes.FOX_FOOD_TARGET)).thenReturn(200L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(200L)).thenReturn(food);
        when(food.isDead()).thenReturn(false);
        when(food.getDimension()).thenReturn(dimension);
        when(food.getLocation()).thenReturn(
                new Location3d(2, 0, 0, dimension),
                new Location3d(1, 0, 0, dimension)
        );
        when(food.getEyeHeight()).thenReturn(0.1);
        when(food.getItemStack()).thenReturn(stack);
        when(stack.getCount()).thenReturn(3);
        when(stack.getItemType()).thenReturn(type);
        when(type.hasItemTag(ItemTags.IS_FOOD)).thenReturn(true);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        assertTrue(executor.execute(fox));
        verify(fox).setMoveTarget(any(Vector3dc.class));

        assertFalse(executor.execute(fox));
        verify(stack).setCount(2);
        verify(food).broadcastState();
        verify(food, never()).remove();
        verify(memory).clear(MemoryTypes.FOX_FOOD_TARGET);
    }

    /**
     * A target within collision-box reach receives one bite after preparation even when its centers are not
     * coincident. The bite boundary uses the nearest points on both world-space boxes.
     */
    @Test
    void boundingBoxOverlapEntersMeleePreparation() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(0.8, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(target.attack(any())).thenReturn(true);
        stubCollisionBoxes(fox, target);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);
        when(manager.getEntities()).thenReturn(Map.of());

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        for (int tick = 0; tick < 3; tick++) {
            assertTrue(executor.execute(fox));
        }

        verify(target).attack(any());
        verify(fox, never()).setMotion(any());
    }

    /**
     * A removed target clears the sensor-selected memory and releases pose state instead of leaving a stale hunt
     * active until the next periodic prey scan.
     */
    @Test
    void invalidTargetClearsAttackMemory() {
        var fox = mock(EntityIntelligent.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(manager.getEntity(100L)).thenReturn(null);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);
        assertFalse(executor.execute(fox));

        verify(memory).clear(MemoryTypes.ATTACK_TARGET);
    }

    /**
     * Clears a sensor target immediately after it leaves the six-block acquisition radius, without waiting for scans.
     */
    @Test
    void targetLeavingPreyRangeIsReleased() {
        var fox = mock(EntityIntelligent.class);
        var target = mock(EntityLiving.class);
        var memory = mock(MemoryStorage.class);
        var behaviorGroup = mock(BehaviorGroup.class);
        var dimension = mock(Dimension.class);
        var manager = mock(EntityManager.class);
        when(fox.getMemoryStorage()).thenReturn(memory);
        when(fox.getBehaviorGroup()).thenReturn(behaviorGroup);
        when(fox.getDimension()).thenReturn(dimension);
        when(fox.getLocation()).thenReturn(new Location3d(0, 0, 0, dimension));
        when(target.getDimension()).thenReturn(dimension);
        when(target.getLocation()).thenReturn(new Location3d(6.1, 0, 0, dimension));
        when(target.isDead()).thenReturn(false);
        when(memory.get(MemoryTypes.ATTACK_TARGET)).thenReturn(100L);
        when(dimension.getEntityManager()).thenReturn(manager);
        when(manager.getEntity(100L)).thenReturn(target);

        var executor = new FoxPounceExecutor();
        executor.onStart(fox);

        assertFalse(executor.execute(fox));
        verify(memory).clear(MemoryTypes.ATTACK_TARGET);
    }

    /**
     * Answers with a location-relative collision box so tests exercise actual surface separation as targets move.
     */
    private static void stubCollisionBoxes(EntityIntelligent fox, EntityLiving target) {
        when(fox.getOffsetAABB()).thenAnswer(invocation -> collisionBox(fox.getLocation()));
        when(target.getOffsetAABB()).thenAnswer(invocation -> collisionBox(target.getLocation()));
        when(fox.hasGravity()).thenReturn(true);
        when(fox.getGravity()).thenReturn(0.08);
        when(fox.getDragFactorInAir()).thenReturn(0.02);
        when(fox.getDragFactorOnGround()).thenReturn(0.09);
        var support = mock(Block.class);
        var stateData = mock(BlockStateData.class);
        when(support.getBlockStateData()).thenReturn(stateData);
        when(stateData.friction()).thenReturn(0.6f);
        when(fox.getBlockStateStandingOn()).thenReturn(support);
    }

    /**
     * Creates the compact world-space boxes used to model Fox and Chicken reach in executor tests.
     */
    private static AABBd collisionBox(Location3dc location) {
        return new AABBd(
                location.x() - 0.3, location.y(), location.z() - 0.3,
                location.x() + 0.3, location.y() + 0.7, location.z() + 0.3
        );
    }
}
