package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryType;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.sound.AttackSound;
import org.joml.Vector3d;

/**
 * {@code MeleeAttackExecutor} chases and attacks a living entity identified by
 * a memory key. The executor rejects dead targets and players outside survival
 * or adventure mode, stops beyond its tracking radius, and updates route
 * requests when target identity or meaningful displacement invalidates the
 * current pursuit destination.
 *
 * <p>
 * Attack eligibility combines range with a timer that resets only after
 * successful damage. Failed attacks still emit swing and sound feedback but can
 * retry on the next execution. Optional fire spreading applies only to
 * successful hits from a burning attacker. Cleanup clears movement and look
 * targets, disables pitch, installs the default movement speed, and optionally
 * removes the target memory rather than restoring prior control settings.
 *
 * <p>
 * Pursuit stores the target identity alongside its last route destination.
 * The destination changes when a different target is selected, the current
 * target moves four blocks from that goal, or the entity reaches the old goal
 * while remaining outside attack range. Look tracking still follows the live
 * target position, so visual tracking can remain responsive without replacing
 * usable route segments for every small position update. Zombie nearest-player
 * pursuits leave look-memory ownership to {@code ZombieIdleLookExecutor}, which
 * also tracks detected players before movement starts; other melee executors
 * continue to publish their own target look point.
 */
public class MeleeAttackExecutor implements BehaviorExecutor {

    /**
     * {@code DEFAULT_ATTACK_RANGE} supplies the default melee radius so its
     * squared comparison uses a two-and-a-half square-block limit for target
     * distance.
     */
    protected static final double DEFAULT_ATTACK_RANGE = Math.sqrt(2.5);
    // Both thresholds decide when a retained pursuit goal is stale enough to replace its current route after
    // meaningful target movement or arrival at the previous destination.
    /**
     * Squared block displacement that requires a new target route.
     */
    protected static final double TARGET_REPATH_DISTANCE_SQUARED = 16.0;
    /**
     * Squared block distance that counts as reaching the saved route goal.
     */
    protected static final double ROUTE_GOAL_REACHED_DISTANCE_SQUARED = 1.0;

    /**
     * Attack target runtime-ID key.
     */
    protected final MemoryType<Long> targetIdMemory;
    /**
     * Chase movement speed value.
     */
    protected final float speed;
    /**
     * Maximum squared target tracking distance.
     */
    protected final double maxSenseRangeSquared;
    /**
     * Target memory cleanup enable flag.
     */
    protected final boolean clearTargetAfterLose;
    /**
     * Successful-hit spacing in execution ticks.
     */
    protected final int coolDown;
    /**
     * Maximum squared melee attack distance.
     */
    protected final double attackRangeSquared;
    /**
     * Successful-hit fire transfer flag.
     */
    private final boolean canSpreadOnFire;
    /**
     * Whether the Zombie's core look behavior owns this nearest-player memory for this executor instance.
     */
    private final boolean playerLookManagedSeparately;

    /**
     * {@code attackTick} counts executions since activation or the last
     * successful hit. Failed damage attempts leave it unchanged after the tick
     * increment, permitting immediate retries.
     */
    protected int attackTick;
    /**
     * Latest resolved attack target position.
     */
    protected Vector3d lastTargetPos;
    /**
     * Runtime ID whose position supplied {@code lastTargetPos}.
     */
    protected Long lastTargetId;

    /**
     * Creates a melee executor using the default attack radius and preserving
     * target memory on cleanup. Fire spreading is disabled, and both range
     * inputs are interpreted as block distances before squared comparisons.
     */
    public MeleeAttackExecutor(MemoryType<Long> targetIdMemory, float speed, double maxSenseRange, int coolDown) {
        this(targetIdMemory, speed, maxSenseRange, false, coolDown, DEFAULT_ATTACK_RANGE, false);
    }

    /**
     * Creates a melee executor with a custom attack radius and retained target
     * memory. Fire spreading is disabled, and the supplied tracking and attack
     * distances are squared for later comparisons.
     */
    public MeleeAttackExecutor(MemoryType<Long> targetIdMemory, float speed, double maxSenseRange,
                               int coolDown, double attackRange) {
        this(targetIdMemory, speed, maxSenseRange, false, coolDown, attackRange, false);
    }

    /**
     * Creates a melee executor with configurable target cleanup and the default
     * attack radius. Fire spreading is disabled, while tracking distance and
     * attack cooldown retain the supplied behavior settings.
     */
    public MeleeAttackExecutor(MemoryType<Long> targetIdMemory, float speed, double maxSenseRange,
                               boolean clearTargetAfterLose, int coolDown) {
        this(targetIdMemory, speed, maxSenseRange, clearTargetAfterLose, coolDown, DEFAULT_ATTACK_RANGE, false);
    }

    /**
     * Creates a melee executor retaining target, movement, cleanup, cooldown,
     * and fire settings. Tracking and attack ranges are squared without sign
     * validation, so callers should supply meaningful nonnegative block
     * distances. When {@code targetIdMemory} is
     * {@code MemoryTypes.NEAREST_PLAYER}, the Zombie core look behavior owns
     * player tracking and this executor leaves shared look memory unchanged.
     */
    public MeleeAttackExecutor(MemoryType<Long> targetIdMemory, float speed, double maxSenseRange,
                               boolean clearTargetAfterLose, int coolDown, double attackRange, boolean canSpreadOnFire) {
        this.targetIdMemory = targetIdMemory;
        this.speed = speed;
        // Compare squared block distances later without computing a square root per tick.
        this.maxSenseRangeSquared = maxSenseRange * maxSenseRange;
        this.clearTargetAfterLose = clearTargetAfterLose;
        this.coolDown = coolDown;
        this.attackRangeSquared = attackRange * attackRange;
        this.canSpreadOnFire = canSpreadOnFire;
        this.playerLookManagedSeparately = targetIdMemory == MemoryTypes.NEAREST_PLAYER;
    }

    /**
     * Resets attack tracking and installs chase speed with pitch enabled.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        attackTick = 0;
        lastTargetPos = null;
        lastTargetId = null;
        entity.setMovementSpeed(speed);
        entity.setPitchEnabled(true);
    }

    /**
     * Chases a valid resolved target and attempts damage when range and
     * cooldown permit. A missing or invalid target, excessive tracking
     * distance, or nonpositive calculated damage ends execution. Current
     * movement speed and pitch are reapplied while chasing if other work
     * changed them.
     *
     * <p>
     * The route destination retains one vector reference until the target
     * changes identity, moves at least four blocks from the saved destination,
     * or the entity reaches that destination while still outside attack range.
     * These conditions keep small player movements from repeatedly invalidating
     * asynchronous searches, while look tracking still uses the current target
     * position. Attacks require the incremented timer to exceed {@code coolDown};
     * only successful damage resets it. Failed damage still produces animation and sound, while
     * optional fire transfer extends the victim's burning time to at least
     * forty ticks.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        attackTick++;

        var targetId = entity.getMemoryStorage().get(targetIdMemory);
        if (targetId == null) {
            return false;
        }

        var targetEntity = entity.getDimension().getEntityManager().getEntity(targetId);
        if (!(targetEntity instanceof EntityLiving targetLiving) || !isTargetValid(targetEntity)) {
            return false;
        }

        var targetLoc = targetEntity.getLocation();
        var entityLoc = entity.getLocation();
        var distanceSquared = entityLoc.distanceSquared(targetLoc);
        if (distanceSquared > maxSenseRangeSquared) {
            return false;
        }

        if (!entity.isPitchEnabled()) {
            entity.setPitchEnabled(true);
        }
        if (entity.getMovementSpeed() != speed) {
            entity.setMovementSpeed(speed);
        }

        boolean targetChanged = lastTargetId == null || !lastTargetId.equals(targetId);
        boolean targetMovedEnough = lastTargetPos == null
                || lastTargetPos.distanceSquared(targetLoc) >= TARGET_REPATH_DISTANCE_SQUARED;
        boolean reachedOldDestination = lastTargetPos != null
                && entityLoc.distanceSquared(lastTargetPos) <= ROUTE_GOAL_REACHED_DISTANCE_SQUARED
                && distanceSquared > attackRangeSquared;
        if (targetChanged || targetMovedEnough || reachedOldDestination) {
            lastTargetPos = new Vector3d(targetLoc.x(), targetLoc.y(), targetLoc.z());
            lastTargetId = targetId;
            entity.setMoveTarget(lastTargetPos);
            entity.getBehaviorGroup().setRouteUpdateRequired(true);
        }

        if (!playerLookManagedSeparately) {
            EntityControlHelper.setLookTarget(entity, new Vector3d(
                    targetLoc.x(), targetLoc.y() + targetEntity.getEyeHeight(), targetLoc.z()
            ));
        }

        if (distanceSquared <= attackRangeSquared && attackTick > coolDown) {
            var damage = getAttackDamage(entity, targetLiving);
            if (damage <= 0) {
                return false;
            }

            var attackSuccess = targetLiving.attack(DamageContainer.entityAttack(entity, damage));
            if (attackSuccess && entity.isOnFire() && canSpreadOnFire) {
                // A transferred flame supplies at least two seconds of burning.
                targetLiving.setOnFireTicks(Math.max(targetLiving.getOnFireTicks(), 40));
            }
            entity.applyAction(SimpleEntityAction.SWING_ARM);
            entity.getDimension().addSound(targetLoc, new AttackSound(attackSuccess));
            if (attackSuccess) {
                attackTick = 0;
            }
        }

        return true;
    }

    /**
     * Clears chase movement, disables pitch, and installs the default movement
     * speed. The configured cleanup flag additionally clears target memory;
     * previous pitch and speed values are not restored. Retaliation-target
     * executors clear their look memory, while nearest-player executions leave
     * it to the Zombie's core look behavior.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        EntityControlHelper.removeRouteTarget(entity);
        if (!playerLookManagedSeparately) {
            EntityControlHelper.removeLookTarget(entity);
        }
        entity.setPitchEnabled(false);
        entity.setMovementSpeed(MemoryTypes.MOVEMENT_SPEED.defaultData().get());
        lastTargetPos = null;
        lastTargetId = null;
        if (clearTargetAfterLose) {
            entity.getMemoryStorage().clear(targetIdMemory);
        }
    }

    /**
     * Uses normal-stop cleanup to release melee movement and target state.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        onStop(entity);
    }

    /**
     * Returns whether the target is alive and eligible for melee pursuit.
     * Players must be in survival or adventure mode, while other living targets
     * require no game-mode check.
     */
    protected boolean isTargetValid(Entity targetEntity) {
        if (!targetEntity.isAlive()) {
            return false;
        }

        if (targetEntity instanceof EntityPlayer player) {
            var gameMode = player.getGameMode();
            return gameMode == GameMode.SURVIVAL || gameMode == GameMode.ADVENTURE;
        }

        return true;
    }

    /**
     * Calculates melee damage by selecting the larger difficulty base and
     * held-item result. Difficulty supplies zero on peaceful, two and a half on
     * easy, three on normal, and four and a half on hard. An entity without
     * container-holder capability uses only that base.
     *
     * <p>
     * A container holder calculates the held item's damage against {@code
     * victim} and compares it with the base. Positive item damage can therefore
     * keep a peaceful attack eligible, while a lower item result cannot reduce
     * the difficulty base. Container holders must provide an {@code
     * ENTITY_HAND} container and a usable held stack; missing equipment does
     * not select a fallback in this helper.
     */
    protected float getAttackDamage(EntityIntelligent entity, EntityLiving victim) {
        var damage = switch (entity.getWorld().getWorldData().getDifficulty()) {
            case PEACEFUL -> 0f;
            case EASY -> 2.5f;
            case NORMAL -> 3f;
            case HARD -> 4.5f;
        };

        if (entity instanceof EntityContainerHolderComponent containerHolderComponent) {
            var itemDamage = containerHolderComponent.getContainer(ContainerTypes.ENTITY_HAND).getItemInHand().calculateAttackDamage(entity, victim);
            damage = Math.max(damage, itemDamage);
        }

        return damage;
    }
}
