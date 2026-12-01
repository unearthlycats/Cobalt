package org.allaymc.api.entity.component;

/**
 * {@code EntityHeadYawComponent} exposes an entity's head rotation separately
 * from its body rotation. Head yaw uses degrees and can change without
 * replacing the entity location's body yaw, allowing movement encoding to
 * represent where the entity looks independently of its facing. Stored angles
 * may remain outside {@code [-180, 180]} so successive packets preserve small
 * turns across the signed boundary instead of encoding a nearly complete turn.
 *
 * @author daoge_cmd
 */
public interface EntityHeadYawComponent extends EntityComponent {

    /**
     * Returns the independently stored head yaw angle in degrees.
     */
    double getHeadYaw();

    /**
     * Sets head yaw in degrees independently of body yaw and without normalization. Callers should retain equivalent
     * unwrapped values across updates when smooth packet interpolation depends on a small signed-boundary change.
     */
    void setHeadYaw(double headYaw);
}
