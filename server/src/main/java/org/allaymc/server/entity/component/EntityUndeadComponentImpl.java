package org.allaymc.server.entity.component;

import org.allaymc.api.container.ContainerTypes;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.component.EntityLivingComponent;
import org.allaymc.api.entity.component.EntityUndeadComponent;
import org.allaymc.api.entity.effect.EffectTypes;
import org.allaymc.api.eventbus.EventHandler;
import org.allaymc.api.item.interfaces.ItemAirStack;
import org.allaymc.api.world.Dimension;
import org.allaymc.server.component.annotation.ComponentObject;
import org.allaymc.server.component.annotation.Dependency;
import org.allaymc.server.entity.component.event.CEntityTickEvent;

/**
 * {@code EntityUndeadComponentImpl} applies sunlight ignition rules to undead
 * entities and shares the location-based exposure predicate with shelter AI.
 * Ignition requires direct sky exposure and sufficient internal brightness;
 * water, current fire, fire resistance, disabled per-entity ignition, and a
 * non-air helmet remain additional entity-specific gates.
 *
 * <p>
 * The shared predicate checks only dimension skylight, sky visibility, and
 * adjusted sky brightness. Keeping those environmental checks together lets
 * {@code onTick} and shelter candidate selection agree about which positions
 * actually avoid sunlight combustion, while each caller retains its own
 * entity-state conditions.
 */
public class EntityUndeadComponentImpl implements EntityUndeadComponent {


    /**
     * {@code SUNLIGHT_IGNITE_TICKS} gives accepted sunlight ignition twenty
     * fire ticks, allowing continued exposure to reapply fire after it
     * expires.
     */
    protected static final int SUNLIGHT_IGNITE_TICKS = 20;
    /**
     * {@code MIN_BURN_SKY_LIGHT} requires internal sky brightness of at least
     * twelve before visible-sky exposure can trigger undead sunlight
     * combustion.
     */
    protected static final int MIN_BURN_SKY_LIGHT = 12;

    /**
     * Injected entity checked for sunlight exposure and equipment.
     */
    @ComponentObject
    protected Entity thisEntity;

    /**
     * Living component supplying fire state and status effects.
     */
    @Dependency
    protected EntityLivingComponent livingComponent;

    /**
     * Container holder queried for protective helmet equipment.
     */
    @Dependency
    protected EntityContainerHolderComponent containerHolderComponent;

    /**
     * Checks whether current sunlight exposure should ignite the undead
     * entity. Living state and entity status are checked before the dimension;
     * exposure then requires skylight, visible sky, sufficient internal
     * brightness, dry eyes, no fire resistance, and no protective helmet.
     * {@code isSunlightExposed} shares only the location-dependent checks with
     * shelter selection, while water, current fire, and the per-entity
     * ignition policy remain ignition-specific gates. The configured fire
     * duration is assigned only after every condition passes.
     */
    @EventHandler
    protected void onTick(CEntityTickEvent event) {
        if (!thisEntity.isAlive() || thisEntity.isTouchingWater() || livingComponent.isOnFire() || !ignitedBySunlight()) {
            return;
        }

        var dimension = thisEntity.getDimension();
        var location = thisEntity.getLocation();
        var x = (int) Math.floor(location.x());
        var y = (int) Math.floor(location.y());
        var z = (int) Math.floor(location.z());
        if (!isSunlightExposed(dimension, x, y, z) ||
            thisEntity.isEyesInWater() ||
            livingComponent.hasEffect(EffectTypes.FIRE_RESISTANCE) ||
            hasHelmetProtection()) {
            return;
        }

        livingComponent.setOnFireTicks(SUNLIGHT_IGNITE_TICKS);
    }

    /**
     * Returns whether block coordinates meet the shared sunlight exposure rule.
     * The dimension must provide skylight, the position must have direct sky
     * visibility, and internal sky light must reach {@code MIN_BURN_SKY_LIGHT}.
     * Water, fire duration, resistance, armor, and entity-specific ignition
     * policy are intentionally excluded: {@code onTick} applies those
     * entity-state conditions, while shelter selection asks only whether a
     * candidate position avoids the same sunlight trigger.
     *
     * @param dimension dimension containing the block coordinates
     * @param x block-space X coordinate
     * @param y block-space Y coordinate
     * @param z block-space Z coordinate
     * @return whether the location satisfies the shared sunlight condition
     */
    public static boolean isSunlightExposed(Dimension dimension, int x, int y, int z) {
        return dimension.getDimensionType().hasSkyLight() &&
               dimension.canPosSeeSky(x, y, z) &&
               dimension.getLightEngine().getInternalSkyLight(x, y, z) >= MIN_BURN_SKY_LIGHT;
    }

    /**
     * Returns whether an armor container holds a helmet other than the air
     * singleton.
     */
    protected boolean hasHelmetProtection() {
        return containerHolderComponent.hasContainer(ContainerTypes.ARMOR) &&
               containerHolderComponent.getContainer(ContainerTypes.ARMOR).getHelmet() != ItemAirStack.AIR_STACK;
    }
}
