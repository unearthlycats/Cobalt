package org.allaymc.api.entity.interfaces;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.component.EntityUndeadComponent;

/**
 * {@code EntityStray} identifies stray entities and exposes undead and equipment-container contracts. Its
 * container methods represent the humanlike inventory used to synchronize held items and armor to viewers during
 * normal entity spawning.
 */
public interface EntityStray extends Entity, EntityUndeadComponent, EntityContainerHolderComponent {

}
