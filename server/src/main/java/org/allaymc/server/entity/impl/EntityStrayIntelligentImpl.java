package org.allaymc.server.entity.impl;

import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityStray;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityStrayIntelligentImpl} preserves the typed Stray contract and
 * adds Allay intelligent-mob components for roaming, targeting, and ranged combat.
 */
public class EntityStrayIntelligentImpl extends EntityIntelligentMobImpl implements EntityStray {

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
