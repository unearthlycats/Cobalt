package org.allaymc.server.entity.impl;

import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityStray;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityStrayIntelligentImpl} preserves the typed Stray API while inheriting equipment-container delegation
 * from the shared humanlike intelligent-mob implementation. Its blueprint supplies living, undead, physics, AI,
 * head-yaw, and equipment components for spawn presentation and ranged behavior.
 */
public class EntityStrayIntelligentImpl extends EntityHumanLikeIntelligentMobImpl implements EntityStray {

    /**
     * Creates an unwired Stray implementation for blueprint construction.
     */
    public EntityStrayIntelligentImpl() {
        super();
    }

    /**
     * Creates a Stray implementation from initialization and component providers.
     *
     * @param initInfo entity initialization data
     * @param componentProviders ordered component providers
     */
    public EntityStrayIntelligentImpl(EntityInitInfo initInfo,
                                       List<ComponentProvider<? extends Component>> componentProviders) {
        super(initInfo, componentProviders);
    }

    /**
     * Returns whether normal sunlight combustion applies to Strays.
     */
    @Override
    public boolean ignitedBySunlight() {
        return true;
    }
}
