package org.allaymc.api.entity.interfaces;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.component.EntityUndeadComponent;

/**
 * {@code EntityWitherSkeleton} identifies wither skeletons and exposes undead and equipment-container contracts. Its
 * container methods represent the humanlike inventory used to synchronize held items and armor to viewers during
 * normal entity spawning.
 */
public interface EntityWitherSkeleton extends Entity, EntityUndeadComponent, EntityContainerHolderComponent {

}
