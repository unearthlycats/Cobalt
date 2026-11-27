package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.damage.DamageContainer;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityProjectile;
import org.allaymc.api.math.location.Location3d;
import org.allaymc.api.world.sound.CustomSound;
import org.allaymc.api.world.sound.SoundNames;
import org.allaymc.server.entity.ai.position.SafeTeleportPositionFinder;

import java.util.SplittableRandom;

/**
 * {@code EndermanDamageTeleportExecutor} performs one validated escape teleport for each newly accepted damaging hit.
 * It reads the living component's damage timestamp instead of polling nearby entities, and the teleport API preserves
 * normal cancellable events and viewer updates.
 *
 * <p>
 * The executor biases its search away from an entity attacker and delegates support, fluid, and collision checks to
 * {@code SafeTeleportPositionFinder}. It retains both the handled damage reference and tick, so separate hits accepted
 * during one tick remain distinct while unavailable destinations do not trigger repeated searches for the same hit.
 */
public class EndermanDamageTeleportExecutor implements BehaviorExecutor {

    /**
     * Maximum horizontal escape distance in blocks.
     */
    private static final double ESCAPE_DISTANCE = 8;

    /**
     * Random stream seeded once from this Enderman's runtime identity.
     */
    private SplittableRandom random;
    /**
     * Damage container reference already considered for teleportation.
     */
    private DamageContainer handledDamage;
    /**
     * Entity tick recorded with the handled damage reference.
     */
    private long handledDamageTime;

    /**
     * Seeds this executor's random stream and ignores damage that preceded the current behavior lifecycle.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        random = new SplittableRandom(entity.getRuntimeId());
        handledDamage = entity.getLastDamage();
        handledDamageTime = entity.getLastDamageTime();
    }

    /**
     * Attempts one safe teleport for each newly accepted damage record, including multiple hits in one entity tick.
     * Both container identity and damage tick distinguish accepted hits; validation or a cancelled teleport keeps the
     * current location without retrying that record, while success clears the route and emits the portal sound once.
     * Marking a record before searching makes an empty safe-position result and a cancelled teleport terminal for that
     * hit, while a later accepted hit remains eligible even when its tick timestamp matches the previous record.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        var damage = entity.getLastDamage();
        long damageTime = entity.getLastDamageTime();
        if (damage == null || damage == handledDamage && damageTime == handledDamageTime) {
            return true;
        }
        handledDamage = damage;
        handledDamageTime = damageTime;
        if (!entity.isAlive()) {
            return true;
        }
        Object source = damage.getAttacker();
        Entity attacker = source instanceof EntityProjectile projectile
                ? projectile.getShooter()
                : source instanceof Entity candidate ? candidate : null;
        var current = entity.getLocation();
        var center = new Location3d(current.x(), current.y(), current.z(), current.dimension());
        if (attacker != null && attacker.getDimension() == entity.getDimension() && !attacker.isDead()) {
            double awayX = current.x() - attacker.getLocation().x();
            double awayZ = current.z() - attacker.getLocation().z();
            double lengthSquared = awayX * awayX + awayZ * awayZ;
            if (lengthSquared > 1.0E-6) {
                double scale = ESCAPE_DISTANCE / Math.sqrt(lengthSquared);
                center.set(current.x() + awayX * scale, current.y(), current.z() + awayZ * scale);
            }
        }

        var destination = SafeTeleportPositionFinder.findNearby(entity, center, 2, ESCAPE_DISTANCE, random);
        if (destination != null && entity.teleport(destination)) {
            EntityControlHelper.removeRouteTarget(entity);
            entity.getDimension().addSound(entity.getLocation(), new CustomSound(SoundNames.MOB_ENDERMEN_PORTAL));
        }
        return true;
    }

    /**
     * Stops the private random stream from being reused if this behavior is restarted.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        random = null;
    }
}
