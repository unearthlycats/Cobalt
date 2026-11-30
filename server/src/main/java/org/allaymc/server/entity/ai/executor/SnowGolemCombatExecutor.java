package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.action.SimpleEntityAction;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityLiving;
import org.allaymc.api.entity.interfaces.EntitySnowball;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.world.sound.SimpleSound;
import org.joml.Vector3d;

/**
 * {@code SnowGolemCombatExecutor} pursues hostile targets and fires aimed snowballs for a Snow Golem. Its route and
 * look state follow one resolved target, while a firing cooldown bounds projectile creation.
 *
 * <p>
 * Snowball creation uses the existing projectile entity and physics pipeline, with target-leading direction and
 * vertical elevation applied by the executor. Snow trails run independently of target selection in
 * {@code SnowGolemTrailExecutor}, so losing a combat target cannot disable environmental behavior.
 */
public class SnowGolemCombatExecutor implements BehaviorExecutor {

    /**
     * Maximum target tracking range in blocks.
     */
    private static final double RANGE_SQUARED = 16 * 16;
    /**
     * Firing cooldown in entity ticks.
     */
    private static final int FIRE_COOLDOWN_TICKS = 20;
    /**
     * Remaining firing cooldown.
     */
    private int cooldownTicks;
    /**
     * Retained target route position.
     */
    private final Vector3d routeTarget = new Vector3d();
    /**
     * Retained target look position.
     */
    private final Vector3d lookTarget = new Vector3d();

    /**
     * Starts Snow Golem combat with firing ready and pitch enabled for projectile aim.
     */
    @Override
    public void onStart(EntityIntelligent golem) {
        cooldownTicks = 0;
        golem.setMovementSpeed(0.12f);
        golem.setPitchEnabled(true);
    }

    /**
     * Tracks a hostile target and fires one cooled snowball when ready. Missing or invalid targets clear route and
     * look ownership while combat relinquishes control to roaming; snow-trail placement remains in its independent
     * core behavior.
     */
    @Override
    public boolean execute(EntityIntelligent golem) {
        if (cooldownTicks > 0) {
            cooldownTicks--;
        }

        var targetId = golem.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET);
        if (targetId == null) {
            clearState(golem);
            return false;
        }
        var target = golem.getDimension().getEntityManager().getEntity(targetId);
        if (!(target instanceof EntityLiving living)
                || target.isDead()
                || target.getDimension() != golem.getDimension()
                || golem.getLocation().distanceSquared(target.getLocation()) > RANGE_SQUARED) {
            clearState(golem);
            return false;
        }

        var targetLocation = target.getLocation();
        lookTarget.set(targetLocation.x(), targetLocation.y() + target.getEyeHeight(), targetLocation.z());
        if (golem.getLookTarget() != lookTarget) {
            EntityControlHelper.setLookTarget(golem, lookTarget);
        }
        routeTarget.set(targetLocation.x(), targetLocation.y(), targetLocation.z());
        EntityControlHelper.setRouteTarget(golem, routeTarget);

        if (cooldownTicks == 0 && golem.getLocation().distanceSquared(targetLocation) <= RANGE_SQUARED) {
            fireSnowball(golem, living);
            cooldownTicks = FIRE_COOLDOWN_TICKS;
        }
        return true;
    }

    /**
     * Releases route and look ownership when combat is interrupted.
     *
     * @param golem Snow Golem leaving combat
     */
    @Override
    public void onInterrupt(EntityIntelligent golem) {
        clearState(golem);
    }

    /**
     * Releases route and look ownership after combat stops.
     *
     * @param golem Snow Golem stopping combat
     */
    @Override
    public void onStop(EntityIntelligent golem) {
        clearState(golem);
    }

    /**
     * Creates one aimed snowball through the existing projectile pipeline.
     *
     * @param golem firing entity
     * @param target living hostile target
     */
    private static void fireSnowball(EntityIntelligent golem, EntityLiving target) {
        var origin = golem.getLocation();
        var destination = target.getLocation();
        var direction = new Vector3d(
                destination.x() - origin.x(),
                destination.y() + target.getEyeHeight() - (origin.y() + golem.getEyeHeight()),
                destination.z() - origin.z()
        ).normalize();
        var shootPosition = new Vector3d(
                origin.x() + direction.x() * 0.5,
                origin.y() + golem.getEyeHeight(),
                origin.z() + direction.z() * 0.5
        );
        EntitySnowball snowball = EntityTypes.SNOWBALL.createEntity(
                EntityInitInfo.builder()
                        .dimension(golem.getDimension())
                        .pos(shootPosition)
                        .motion(direction.mul(1.4))
                        .build()
        );
        snowball.setShooter(golem);
        golem.getDimension().getEntityManager().addEntity(snowball);
        golem.getDimension().addSound(shootPosition, SimpleSound.BOW_SHOOT);
        golem.applyAction(SimpleEntityAction.SWING_ARM);
    }

    /**
     * Clears only route and look values owned by this executor.
     *
     * @param golem Snow Golem clearing combat state
     */
    private void clearState(EntityIntelligent golem) {
        EntityControlHelper.removeRouteTarget(golem);
        if (golem.getLookTarget() == lookTarget) {
            EntityControlHelper.removeLookTarget(golem);
        }
    }
}
