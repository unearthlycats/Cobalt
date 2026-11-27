package org.allaymc.api.entity.interfaces;

import org.allaymc.api.entity.component.EntityBabyComponent;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.component.EntityUndeadComponent;

/**
 * {@code EntityHusk} represents an undead humanoid with living movement,
 * behavior-group AI, independent head rotation, baby form, and equipment
 * capabilities. Its component contracts let the server apply zombie-family
 * pursuit and melee behavior while suppressing the sunlight ignition used by
 * other undead entities.
 */
public interface EntityHusk extends EntityIntelligent, EntityHeadYawComponent, EntityUndeadComponent,
        EntityContainerHolderComponent, EntityBabyComponent {

    /**
     * Returns {@code false} so daylight exposure never ignites a Husk. The
     * undead tick handler still applies its environmental checks to other
     * undead entities. The configured component checks this result before
     * querying sky visibility, light level, or helmet protection.
     */
    @Override
    default boolean ignitedBySunlight() {
        return false;
    }
}
