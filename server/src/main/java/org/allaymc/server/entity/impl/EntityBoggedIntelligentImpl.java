package org.allaymc.server.entity.impl;

import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityBogged;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityBoggedIntelligentImpl} combines the typed Bogged API with equipment-container delegation from the
 * shared humanlike intelligent-mob implementation. Its blueprint supplies living, undead, physics, AI, head-yaw, and
 * equipment components for spawn presentation and ranged behavior.
 */
public class EntityBoggedIntelligentImpl extends EntityHumanLikeIntelligentMobImpl implements EntityBogged {

    /**
     * Creates an unwired Bogged implementation for blueprint construction.
     */
    public EntityBoggedIntelligentImpl() {
        super();
    }

    /**
     * Creates a Bogged implementation from initialization and component providers.
     *
     * @param initInfo entity initialization data
     * @param componentProviders ordered component providers
     */
    public EntityBoggedIntelligentImpl(EntityInitInfo initInfo,
                                       List<ComponentProvider<? extends Component>> componentProviders) {
        super(initInfo, componentProviders);
    }

    /**
     * Returns whether normal sunlight combustion applies to Boggeds.
     */
    @Override
    public boolean ignitedBySunlight() {
        return true;
    }
}
