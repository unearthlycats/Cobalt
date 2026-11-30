package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.world.sound.AttackSound;
import org.joml.Vector3d;

/**
 * {@code IronGolemMeleeAttackExecutor} adds a client-visible windup and physical launch to ordinary melee pursuit.
 * The inherited target validation and damage calculation preserve the common combat rules while this executor owns
 * the golem-specific attack phases.
 *
 * <p>
 * The golem approaches a valid target until it enters attack range, then stops route movement and enables the
 * {@code DELAYED_ATTACK} metadata flag during a fixed windup. One damage attempt applies configured vertical
 * knockback through the ordinary living-entity pipeline; swing feedback follows that attempt even when a listener
 * rejects damage. Recovery and a memory-backed cooldown prevent behavior restarts from repeating the attack.
 */
public class IronGolemMeleeAttackExecutor extends MeleeAttackExecutor {

    /**
     * Windup duration before the golem strikes, in entity ticks.
     */
    private static final int WINDUP_TICKS = 10;
    /**
     * Movement recovery after the strike, in entity ticks.
     */
    private static final int RECOVERY_TICKS = 6;
    /**
     * Minimum interval between attack attempts, in entity ticks.
     */
    private static final long ATTACK_COOLDOWN_TICKS = 30;
    /**
     * Squared reach at which the golem stops approaching and starts its windup.
     */
    private static final double GOLEM_ATTACK_RANGE_SQUARED = 3.0 * 3.0;
    /**
     * Horizontal impulse applied by the golem's attack.
     */
    private static final double ATTACK_KNOCKBACK = 0.35;
    /**
     * Vertical impulse applied by the golem's attack.
     */
    private static final double ATTACK_VERTICAL_KNOCKBACK = 0.8;

    /**
     * Entity ticks elapsed in the current windup.
     */
    private int windupTicks;
    /**
     * Entity ticks remaining before route movement resumes after a strike.
     */
    private int recoveryTicks;
    /**
     * Reused world-space look destination for the active target.
     */
    private final Vector3d lookTarget = new Vector3d();

    /**
     * Creates the golem melee behavior with the established target range, movement speed, and difficulty damage.
     */
    public IronGolemMeleeAttackExecutor() {
        super(MemoryTypes.ATTACK_TARGET, 0.10f, 24, true, 20, 3.0, false);
    }

    /**
     * Resets windup and recovery state while retaining cooldown memory from an earlier behavior activation. The
     * superclass also installs chase speed and clears its saved route identity.
     */
    @Override
    public void onStart(EntityIntelligent golem) {
        super.onStart(golem);
        windupTicks = 0;
        recoveryTicks = 0;
        setAttackPose(golem, false);
    }

    /**
     * Pursues a valid target, performs one windup and strike in range, and returns whether pursuit remains active.
     * Invalid or distant targets end the behavior through the inherited normal-stop cleanup.
     *
     * <p>
     * Outside attack range, the executor cancels an unfinished windup and refreshes the route only when target
     * identity or meaningful displacement changes. Inside range, it removes the route before starting the delayed
     * attack flag, so the walk controller cannot keep steering the golem through its raised-arm preparation.
     *
     * <p>
     * The strike submits damage with separate horizontal and vertical knockback strengths, then records cooldown
     * regardless of damage-event acceptance. This prevents a cancelled hit from repeating every behavior tick; the
     * inherited physics pipeline and walk-controller damage hold preserve the resulting launch.
     */
    @Override
    public boolean execute(EntityIntelligent golem) {
        var targetId = golem.getMemoryStorage().get(targetIdMemory);
        if (targetId == null) {
            return false;
        }

        var target = golem.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving livingTarget) || !isTargetValid(target)) {
            return false;
        }

        var targetLocation = target.getLocation();
        var golemLocation = golem.getLocation();
        double distanceSquared = golemLocation.distanceSquared(targetLocation);
        if (distanceSquared > maxSenseRangeSquared) {
            return false;
        }

        if (!golem.isPitchEnabled()) {
            golem.setPitchEnabled(true);
        }
        if (golem.getMovementSpeed() != speed) {
            golem.setMovementSpeed(speed);
        }
        updateLookTarget(golem, targetLocation, target.getEyeHeight());

        if (distanceSquared > GOLEM_ATTACK_RANGE_SQUARED) {
            setAttackPose(golem, false);
            windupTicks = 0;
            if (recoveryTicks > 0) {
                recoveryTicks--;
            }
            updateRoute(golem, targetId, targetLocation, golemLocation, distanceSquared);
            return true;
        }

        EntityControlHelper.removeRouteTarget(golem);
        lastTargetPos = null;
        lastTargetId = null;
        if (recoveryTicks > 0) {
            recoveryTicks--;
            return true;
        }
        if (golem.getTick() < golem.getMemoryStorage().get(MemoryTypes.IRON_GOLEM_ATTACK_COOLDOWN_UNTIL)) {
            return true;
        }

        setAttackPose(golem, true);
        windupTicks++;
        if (windupTicks >= WINDUP_TICKS) {
            strike(golem, livingTarget);
            windupTicks = 0;
            recoveryTicks = RECOVERY_TICKS;
            golem.getMemoryStorage().put(
                    MemoryTypes.IRON_GOLEM_ATTACK_COOLDOWN_UNTIL,
                    golem.getTick() + ATTACK_COOLDOWN_TICKS
            );
            setAttackPose(golem, false);
        }
        return true;
    }

    /**
     * Clears the delayed-attack flag before releasing inherited movement and target state. The cooldown timestamp is
     * stored in entity memory and therefore survives this normal scheduler lifecycle transition.
     */
    @Override
    public void onStop(EntityIntelligent golem) {
        setAttackPose(golem, false);
        super.onStop(golem);
    }

    /**
     * Clears the delayed-attack flag when another behavior interrupts pursuit, then delegates route cleanup to the
     * inherited melee lifecycle. The target sensor remains responsible for selecting a later target.
     */
    @Override
    public void onInterrupt(EntityIntelligent golem) {
        setAttackPose(golem, false);
        super.onInterrupt(golem);
    }

    /**
     * Updates the route when target identity, target position, or arrival makes the saved destination stale.
     */
    private void updateRoute(
            EntityIntelligent golem,
            long targetId,
            Location3dc targetLocation,
            Location3dc golemLocation,
            double distanceSquared
    ) {
        boolean targetChanged = lastTargetId == null || !lastTargetId.equals(targetId);
        boolean targetMovedEnough = lastTargetPos == null
                || lastTargetPos.distanceSquared(targetLocation) >= TARGET_REPATH_DISTANCE_SQUARED;
        boolean reachedOldDestination = lastTargetPos != null
                && golemLocation.distanceSquared(lastTargetPos) <= ROUTE_GOAL_REACHED_DISTANCE_SQUARED
                && distanceSquared > GOLEM_ATTACK_RANGE_SQUARED;
        if (targetChanged || targetMovedEnough || reachedOldDestination) {
            lastTargetPos = new Vector3d(targetLocation.x(), targetLocation.y(), targetLocation.z());
            lastTargetId = targetId;
            EntityControlHelper.setRouteTarget(golem, lastTargetPos);
        }
    }

    /**
     * Mutates the retained look vector toward the target's eyes for the look controller to consume.
     */
    private void updateLookTarget(EntityIntelligent golem, Location3dc location, double eyeHeight) {
        lookTarget.set(location.x(), location.y() + eyeHeight, location.z());
        if (golem.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(golem, lookTarget);
        }
    }

    /**
     * Attempts one damage event with a vertical impulse, then emits the ordinary swing and hit sound feedback.
     */
    private void strike(EntityIntelligent golem, EntityLiving target) {
        float damageAmount = getAttackDamage(golem, target);
        boolean attackAccepted = false;
        if (damageAmount > 0) {
            var damage = DamageContainer.entityAttack(golem, damageAmount);
            damage.setKnockback(ATTACK_KNOCKBACK);
            damage.setKnockbackVertical(ATTACK_VERTICAL_KNOCKBACK);
            attackAccepted = target.attack(damage);
        }
        golem.applyAction(SimpleEntityAction.SWING_ARM);
        golem.getDimension().addSound(target.getLocation(), new AttackSound(attackAccepted));
    }

    /**
     * Changes the network-visible raised-arm state only when its value changes.
     */
    private void setAttackPose(EntityIntelligent golem, boolean attacking) {
        var memory = golem.getMemoryStorage();
        if (Boolean.TRUE.equals(memory.get(MemoryTypes.IRON_GOLEM_ATTACKING)) == attacking) {
            return;
        }
        memory.put(MemoryTypes.IRON_GOLEM_ATTACKING, attacking);
        golem.getBehaviorGroup().addSyncedAction(golem::broadcastState);
    }
}
