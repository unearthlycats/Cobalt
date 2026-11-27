package org.allaymc.api.entity.interfaces;

import org.allaymc.api.entity.component.EntityBabyComponent;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.api.entity.component.EntityUndeadComponent;

/**
 * {@code EntityZombieVillager} represents a legacy undead villager with
 * intelligent movement, behavior-group AI, head rotation, baby form, and
 * equipment capabilities. The component contracts let the server apply
 * zombie-family pursuit, melee combat, retaliation, and sunlight ignition
 * without treating the entity as a generic base entity.
 */
public interface EntityZombieVillager extends EntityIntelligent, EntityHeadYawComponent, EntityUndeadComponent,
        EntityContainerHolderComponent, EntityBabyComponent {

}
