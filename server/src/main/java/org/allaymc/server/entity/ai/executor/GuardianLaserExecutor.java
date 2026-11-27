package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.location.Location3dc;
import org.allaymc.api.player.GameMode;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.allaymc.server.entity.ai.sensor.EntityPerception;
import org.joml.Vector3d;

/**
 * {@code GuardianLaserExecutor} performs a stateful three-dimensional laser
 * attack for Guardian and Elder Guardian entities. It retains one target,
 * charges before damage, keeps the target in sight, and separates cooldown,
 * route ownership, and client-target metadata.
 *
 * <p>
 * The executor does not repeatedly replace a retained route when a nearby
 * player moves slightly. It keeps pursuit for targets outside the ideal laser
 * band, stops movement inside range, and applies damage only after a full
 * charge and valid line of sight. Creative and spectator targets are excluded
 * by the shared combat sensor and rejected again by this executor.
 */
public class GuardianLaserExecutor implements BehaviorExecutor {

    /**
     * Charge duration before one laser hit is accepted.
     */
    private static final int CHARGE_TICKS = 40;
    /**
     * Recovery ticks after one successful charge.
     */
    private static final int COOLDOWN_TICKS = 20;
    /**
     * Maximum player targeting radius.
     */
    private final double range;
    /**
     * Damage accepted once per successful charge.
     */
    private final float damage;
    /**
     * Reused route and look target vector.
     */
    private final Vector3d lookTarget = new Vector3d();
    /**
     * Reused 3D route destination.
     */
    private final Vector3d routeTarget = new Vector3d();
    /**
     * Runtime target associated with the retained route.
     */
    private Long routeTargetId;

    /**
     * Creates a ranged aquatic attack with species-specific range and damage.
     *
     * @param range maximum visible targeting distance
     * @param damage damage applied once after charge completion
     */
    public GuardianLaserExecutor(double range, float damage) {
        if (!Double.isFinite(range) || range <= 0 || !Float.isFinite(damage) || damage <= 0) {
            throw new IllegalArgumentException("Guardian range and damage must be positive and finite");
        }
        this.range = range;
        this.damage = damage;
    }

    /**
     * Installs aquatic pursuit speed and resets shared charge state for this
     * activation. Existing cooldown memory remains owned across interruptions.
     *
     * @param guardian Guardian or Elder Guardian beginning the combat behavior
     */
    @Override
    public void onStart(EntityIntelligent guardian) {
        routeTargetId = null;
        guardian.setMovementSpeed(0.12f);
        guardian.setPitchEnabled(true);
        guardian.getMemoryStorage().put(MemoryTypes.GUARDIAN_ATTACK_TICKS, 0);
    }

    /**
     * Charges, tracks, pursues, or damages one valid player target. Missing,
     * distant, blocked, creative, spectator, or dead targets clear the laser
     * state and route so generic 3D roaming can resume cleanly.
     *
     * @param guardian aquatic hostile executing the laser behavior
     * @return true while a valid target keeps the behavior active
     */
    @Override
    public boolean execute(EntityIntelligent guardian) {
        var memory = guardian.getMemoryStorage();
        int cooldown = memory.get(MemoryTypes.GUARDIAN_ATTACK_COOLDOWN);
        if (cooldown > 0) {
            // Preserve target tracking while stopping route motion, preventing
            // the cooldown from snapping the Guardian away from a moving player.
            memory.put(MemoryTypes.GUARDIAN_ATTACK_COOLDOWN, cooldown - 1);
            if (cooldown - 1 == 0) {
                memory.put(MemoryTypes.GUARDIAN_ATTACK_TICKS, 0);
            }
            var targetId = memory.get(MemoryTypes.ATTACK_TARGET);
            if (targetId != null) {
                var target = guardian.getDimension().getEntityManager().getEntity(targetId);
                if (target instanceof EntityPlayer player
                        && !target.isDead()
                        && isValidPlayerTarget(player)
                        && target.getDimension() == guardian.getDimension()) {
                    var location = target.getLocation();
                    lookTarget.set(location.x(), location.y() + target.getEyeHeight(), location.z());
                    if (guardian.getLookTarget() != lookTarget) {
                        EntityControlHelper.setLookTarget(guardian, lookTarget);
                    }
                    clearRoute(guardian);
                    return true;
                }
            }
            clearCombatState(guardian);
            return true;
        }

        var targetId = memory.get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            clearCombatState(guardian);
            return false;
        }
        var target = guardian.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving livingTarget)
                || !(target instanceof EntityPlayer)
                || target.isDead()
                || !isValidPlayerTarget((EntityPlayer) target)
                || target.getDimension() != guardian.getDimension()) {
            clearCombatState(guardian);
            return false;
        }

        var targetLocation = target.getLocation();
        double distanceSquared = guardian.getLocation().distanceSquared(targetLocation);
        if (distanceSquared > range * range) {
            clearCombatState(guardian);
            return false;
        }
        lookTarget.set(targetLocation.x(), targetLocation.y() + target.getEyeHeight(), targetLocation.z());
        if (guardian.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(guardian, lookTarget);
        }

        if (!EntityPerception.hasLineOfSight(guardian, target)) {
            clearRoute(guardian);
            resetCharge(memory);
            if (distanceSquared > 36) {
                updateRoute(guardian, targetId, targetLocation);
            }
            return true;
        }

        if (distanceSquared > 36) {
            updateRoute(guardian, targetId, targetLocation);
        } else {
            clearRoute(guardian);
        }

        int charge = memory.get(MemoryTypes.GUARDIAN_ATTACK_TICKS);
        if (charge == 0) {
            guardian.getDimension().addSound(
                    guardian.getLocation(),
                    new CustomSound(SoundNames.MOB_GUARDIAN_ATTACK_LOOP)
            );
        }
        charge++;
        memory.put(MemoryTypes.GUARDIAN_ATTACK_TICKS, charge);
        guardian.broadcastState();
        if (charge >= CHARGE_TICKS) {
            // Apply exactly one damage container at charge completion, then
            // disarm the laser so repeated ticks cannot create repeated hits.
            if (livingTarget.attack(DamageContainer.entityAttack(guardian, damage))) {
                guardian.getDimension().addSound(
                        guardian.getLocation(),
                        new CustomSound(SoundNames.MOB_GUARDIAN_FLOP)
                );
            }
            memory.put(MemoryTypes.GUARDIAN_ATTACK_TICKS, 0);
            memory.put(MemoryTypes.GUARDIAN_ATTACK_COOLDOWN, COOLDOWN_TICKS);
            guardian.broadcastState();
        }
        return true;
    }

    /**
     * Clears owned route and look state when higher-priority work interrupts
     * or the laser behavior stops.
     *
     * @param guardian Guardian being interrupted or stopped
     */
    @Override
    public void onInterrupt(EntityIntelligent guardian) {
        clearCombatState(guardian);
    }

    /**
     * Releases transient route, look, and charge state after the behavior stops.
     *
     * @param guardian Guardian leaving the combat behavior
     */
    @Override
    public void onStop(EntityIntelligent guardian) {
        clearCombatState(guardian);
        routeTargetId = null;
    }

    /**
     * Rejects player targets outside survival or adventure game modes.
     */
    private static boolean isValidPlayerTarget(EntityPlayer player) {
        var mode = player.getGameMode();
        return mode == GameMode.SURVIVAL
                || mode == GameMode.ADVENTURE;
    }

    /**
     * Retains the route target until it changes identity or moves more than
     * two blocks from the saved 3D destination.
     */
    private void updateRoute(EntityIntelligent guardian, long targetId, Location3dc location) {
        if (routeTargetId == null || routeTargetId != targetId
                || routeTarget.distanceSquared(location) >= 4) {
            routeTarget.set(location.x(), location.y(), location.z());
            routeTargetId = targetId;
            EntityControlHelper.setRouteTarget(guardian, routeTarget);
        }
    }

    /**
     * Clears route state and only the look target owned by this executor.
     */
    private void clearRouteAndLook(EntityIntelligent guardian) {
        clearRoute(guardian);
        if (guardian.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(guardian);
        }
    }

    /**
     * Clears retained movement route state.
     */
    private void clearRoute(EntityIntelligent guardian) {
        EntityControlHelper.removeRouteTarget(guardian);
        routeTargetId = null;
    }

    /**
     * Resets charge memory to zero before a valid line of sight is restored.
     */
    private static void resetCharge(MemoryStorage memory) {
        if (memory.get(MemoryTypes.GUARDIAN_ATTACK_TICKS) != 0) {
            memory.put(MemoryTypes.GUARDIAN_ATTACK_TICKS, 0);
        }
    }

    /**
     * Clears route, owned look state, and charge progress when combat ends.
     */
    private void clearCombatState(EntityIntelligent guardian) {
        clearRouteAndLook(guardian);
        resetCharge(guardian.getMemoryStorage());
    }
}
