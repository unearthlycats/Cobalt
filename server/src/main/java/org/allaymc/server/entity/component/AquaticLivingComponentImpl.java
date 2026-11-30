package org.allaymc.server.entity.component;

/**
 * {@code AquaticLivingComponentImpl} applies water-only breathing rules to
 * aquatic living entities while preserving Allay's shared damage, effect,
 * health, and death lifecycle. The component reports breathing only when the
 * entity's eyes remain underwater, so small displacements outside water begin
 * normal drowning recovery pressure without disabling aquatic suffocation.
 *
 * <p>
 * This component does not disable movement or teleport an aquatic entity back
 * into fluid. Existing route and physics code remains responsible for recovery
 * and buoyancy, while the living tick periodically advances air and drowning
 * damage using the same shared timer used for every other living entity.
 */
public class AquaticLivingComponentImpl extends EntityLivingComponentImpl {

    /**
     * Creates an aquatic living component with matching initial health and
     * maximum health values.
     *
     * @param health initial and maximum damage points
     */
    public AquaticLivingComponentImpl(float health) {
        super(health, health);
    }

    /**
     * Returns whether this aquatic entity can currently breathe underwater.
     * Air and conduit effects inherited from the parent are intentionally
     * replaced because fish and aquatic mobs must recover air only from eye
     * water, not from ordinary surface breathing.
     *
     * @return whether the entity's eye position remains underwater
     */
    @Override
    public boolean canBreathe() {
        return thisEntity.isEyesInWater();
    }
}
