package org.allaymc.server.entity.component;

/**
 * {@code FlyingEntityPhysicsComponentImpl} gives aerial mobs ordinary
 * block-collision and knockback rules without terrestrial gravity. The base
 * physics component still integrates all three motion axes and clips the full
 * entity bounds against block collision shapes.
 *
 * <p>
 * The gravity flag is initialized directly because component providers create
 * this object before dependency injection and before viewers exist. Calling the
 * public setter at that point would broadcast incomplete state; later motion
 * proposals still use the inherited cancellable setter and collision pipeline.
 * The inherited air drag remains active so released impulses decay naturally,
 * while route steering supplies the acceleration needed to hover or change
 * altitude.
 */
public class FlyingEntityPhysicsComponentImpl extends EntityPhysicsComponentImpl {

    /**
     * Creates airborne physics with gravity disabled before entity initialization.
     * Motion, collision, liquid handling, and knockback retain the shared
     * implementation, while ordinary gravity updates cannot pull a flyer down.
     */
    public FlyingEntityPhysicsComponentImpl() {
        this.hasGravity = false;
    }
}
