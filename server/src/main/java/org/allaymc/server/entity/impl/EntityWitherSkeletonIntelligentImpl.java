package org.allaymc.server.entity.impl;

import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityWitherSkeleton;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityWitherSkeletonIntelligentImpl} preserves the typed Wither Skeleton API while inheriting equipment-
 * container delegation from the shared humanlike intelligent-mob implementation. Its blueprint supplies living,
 * undead, physics, AI, head-yaw, and equipment components for spawn presentation and melee behavior.
 */
public class EntityWitherSkeletonIntelligentImpl extends EntityHumanLikeIntelligentMobImpl implements EntityWitherSkeleton {

    /**
     * Creates an unwired Wither Skeleton implementation for blueprint construction.
     */
    public EntityWitherSkeletonIntelligentImpl() {
        super();
    }

    /**
     * Creates a Wither Skeleton implementation from initialization and component providers.
     *
     * @param initInfo entity initialization data
     * @param componentProviders ordered component providers
     */
    public EntityWitherSkeletonIntelligentImpl(EntityInitInfo initInfo,
                                               List<ComponentProvider<? extends Component>> componentProviders) {
        super(initInfo, componentProviders);
    }

    /**
     * Returns that Wither Skeletons do not ignite from sunlight.
     */
    @Override
    public boolean ignitedBySunlight() {
        return false;
    }
}
