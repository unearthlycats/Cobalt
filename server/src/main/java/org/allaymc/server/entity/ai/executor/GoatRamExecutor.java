package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.joml.Vector3d;

/**
 * {@code GoatRamExecutor} pauses to telegraph a charge, then applies one bounded forward impulse and one impact check.
 * The target sensor supplies stationary, nearby candidates; this executor owns charge timing, damage, cooldown, and
 * client-visible prepare and impact sounds.
 *
 * <p>
 * Preparation never changes the target's position or starts pathfinding. The charge uses the normal cancellable motion
 * setter and ends after contact or a short timeout; the cooldown is stored in entity memory so sensor restarts cannot
 * immediately repeat a ram. Damage travels through the ordinary living-entity pipeline, including its knockback and
 * event rules.
 *
 * <p>
 * The target sensor owns observation and cooldown eligibility, while this executor owns the prepare and charge
 * phases. An accepted motion proposal is the boundary between those phases; a cancelled proposal ends the attempt and
 * records recovery without emitting a jump action or repeatedly retrying the same charge.
 */
public class GoatRamExecutor implements BehaviorExecutor {

    /**
     * Preparation duration in entity ticks.
     */
    private static final int PREPARE_TICKS = 20;
    /**
     * Maximum charge duration in entity ticks.
     */
    private static final int CHARGE_TICKS = 8;
    /**
     * Ram contact range squared in blocks.
     */
    private static final double IMPACT_RANGE_SQUARED = 2.25;
    /**
     * Recovery interval before another candidate can be selected.
     */
    private static final long COOLDOWN_TICKS = 100;
    /**
     * Horizontal charge velocity in blocks per tick.
     */
    private static final double CHARGE_SPEED = 0.55;

    /**
     * Runtime ID captured when the preparation period begins.
     */
    private Long targetId;
    /**
     * Ticks elapsed in preparation or charge.
     */
    private int phaseTicks;
    /**
     * Whether the executor has begun the forward charge.
     */
    private boolean charging;
    /**
     * Reused target eye location for the look controller.
     */
    private final Vector3d lookTarget = new Vector3d();

    /**
     * Starts a fresh telegraph phase while preserving the memory-owned recovery deadline.
     */
    @Override
    public void onStart(EntityIntelligent goat) {
        targetId = goat.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        phaseTicks = 0;
        charging = false;
    }

    /**
     * Telegraphs, charges toward the target once, and applies one impact when within range. Invalid targets end the
     * behavior without damage; every completed attempt writes a cooldown and clears only the matching target memory.
     * Preparation and charge counters live in this executor, while the cooldown survives behavior restarts in memory.
     * A rejected motion proposal ends the phase without an impact, and accepted damage still follows the living
     * component's normal event and knockback handling.
     */
    @Override
    public boolean execute(EntityIntelligent goat) {
        if (targetId == null) {
            return false;
        }
        var target = goat.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving livingTarget)
                || target.isDead()
                || target.getDimension() != goat.getDimension()) {
            return false;
        }
        var targetLocation = target.getLocation();
        var goatLocation = goat.getLocation();
        lookTarget.set(
                targetLocation.x(),
                targetLocation.y() + target.getEyeHeight(),
                targetLocation.z()
        );
        if (goat.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(goat, lookTarget);
        }

        if (!charging) {
            if (phaseTicks == 0) {
                goat.getDimension().addSound(goatLocation, new CustomSound(SoundNames.MOB_GOAT_PREPARE_RAM));
            }
            EntityControlHelper.removeRouteTarget(goat);
            phaseTicks++;
            if (phaseTicks >= PREPARE_TICKS) {
                if (!startCharge(goat, targetLocation)) {
                    finishAttempt(goat);
                    return false;
                }
            }
            return true;
        }

        phaseTicks++;
        if (goatLocation.distanceSquared(targetLocation) <= IMPACT_RANGE_SQUARED) {
            var damage = DamageContainer.entityAttack(goat, 4.0f);
            damage.setKnockback(0.8);
            if (livingTarget.attack(damage)) {
                goat.getDimension().addSound(goatLocation, new CustomSound(SoundNames.MOB_GOAT_RAM_IMPACT));
            }
            finishAttempt(goat);
            return false;
        }
        if (phaseTicks >= PREPARE_TICKS + CHARGE_TICKS) {
            finishAttempt(goat);
            return false;
        }
        return true;
    }

    /**
     * Clears route and look intent when higher-priority work interrupts a ram.
     */
    @Override
    public void onInterrupt(EntityIntelligent goat) {
        clearOwnedTargets(goat);
    }

    /**
     * Releases transient phase state after the ram target disappears or the charge ends.
     */
    @Override
    public void onStop(EntityIntelligent goat) {
        clearOwnedTargets(goat);
        targetId = null;
        phaseTicks = 0;
        charging = false;
    }

    /**
     * Applies the directed charge through the cancellable motion setter and reports whether the charge began.
     * A rejected motion proposal leaves phase ownership unchanged, allowing the caller to finish the attempt and
     * install cooldown without broadcasting a false jump event. Accepted motion records the cooldown before later
     * target observations can restart the behavior, then emits the client-visible jump action exactly once. The caller
     * treats {@code false} as a completed failed attempt and does not advance into the impact phase.
     */
    private boolean startCharge(EntityIntelligent goat, Location3dc targetLocation) {
        var goatLocation = goat.getLocation();
        double dx = targetLocation.x() - goatLocation.x();
        double dz = targetLocation.z() - goatLocation.z();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-6) {
            dx = 0;
            dz = 1;
            length = 1;
        }
        if (!goat.setMotion(new Vector3d(dx / length * CHARGE_SPEED, 0.08, dz / length * CHARGE_SPEED))) {
            return false;
        }
        goat.applyAction(SimpleEntityAction.JUMP);
        goat.getMemoryStorage().put(MemoryTypes.GOAT_RAM_COOLDOWN_UNTIL, goat.getTick() + COOLDOWN_TICKS);
        setRamAttacking(goat, true);
        charging = true;
        return true;
    }

    /**
     * Stores recovery time and removes this executor's target without clearing unrelated memory.
     */
    private void finishAttempt(EntityIntelligent goat) {
        goat.getMemoryStorage().put(MemoryTypes.GOAT_RAM_COOLDOWN_UNTIL, goat.getTick() + COOLDOWN_TICKS);
        setRamAttacking(goat, false);
        if (targetId != null && targetId.equals(goat.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET))) {
            goat.getMemoryStorage().clear(MemoryTypes.ATTACK_TARGET);
        }
    }

    /**
     * Changes the network-visible ram state and queues metadata publication only when that state changes.
     */
    private void setRamAttacking(EntityIntelligent goat, boolean attacking) {
        var memory = goat.getMemoryStorage();
        if (memory.get(MemoryTypes.GOAT_RAM_ATTACKING) == attacking) {
            return;
        }
        memory.put(MemoryTypes.GOAT_RAM_ATTACKING, attacking);
        goat.getBehaviorGroup().addSyncedAction(goat::broadcastState);
    }

    /**
     * Releases route and look references only when this executor still owns them.
     */
    private void clearOwnedTargets(EntityIntelligent goat) {
        EntityControlHelper.removeRouteTarget(goat);
        setRamAttacking(goat, false);
        if (goat.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(goat);
        }
    }
}
