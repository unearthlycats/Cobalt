package org.allaymc.server.entity.impl;

import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntitySkeleton;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntitySkeletonIntelligentImpl} implements the typed Skeleton API on an intelligent-mob base that delegates
 * its equipment-container contract. The family factory supplies living, undead, physics, AI, head-yaw, and humanlike
 * equipment components for the entity blueprint.
 */
public class EntitySkeletonIntelligentImpl extends EntityHumanLikeIntelligentMobImpl implements EntitySkeleton {

    /**
     * Creates an unwired Skeleton implementation for blueprint construction.
     */
    public EntitySkeletonIntelligentImpl() {
        super();
    }

    /**
     * Creates a Skeleton implementation from initialization and component providers.
     *
     * @param initInfo entity initialization data
     * @param componentProviders ordered component providers
     */
    public EntitySkeletonIntelligentImpl(EntityInitInfo initInfo,
                                         List<ComponentProvider<? extends Component>> componentProviders) {
        super(initInfo, componentProviders);
    }

    /**
     * Returns whether normal sunlight combustion applies to Skeletons.
     */
    @Override
    public boolean ignitedBySunlight() {
        return true;
    }
}
