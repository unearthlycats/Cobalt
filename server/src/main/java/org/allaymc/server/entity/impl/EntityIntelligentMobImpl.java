package org.allaymc.server.entity.impl;

import lombok.Getter;
import lombok.experimental.Delegate;
import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.component.EntityHeadYawComponent;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityIntelligentMobImpl} adds independent head-yaw access to the generated intelligent-entity implementation.
 * The type lets default mob registrations compose AI, living state, physics, and head rotation without sharing mutable
 * component instances between entities.
 *
 * <p>
 * The generated {@code EntityIntelligentImpl} already delegates living, AI, physics, and parallel-tick contracts to
 * component providers. This subclass adds only the head-yaw component required by {@code LookController}; callers
 * still supply a complete provider set through {@code ComponentBlueprint}. Its constructors forward the same
 * initialization payload and providers to the generated superclass, which retains normal blueprint injection and
 * lifecycle ordering.
 */
public class EntityIntelligentMobImpl extends EntityIntelligentImpl implements EntityHeadYawComponent {

    /**
     * Component supplying independent head rotation for look control and movement encoding.
     */
    @Getter
    @Delegate
    private EntityHeadYawComponent headYawComponent;

    /**
     * Creates an uninitialized intelligent mob for immediate component-blueprint wiring.
     */
    public EntityIntelligentMobImpl() {
        super();
    }

    /**
     * Creates an intelligent mob from entity initialization data and its component providers.
     * The supplied providers must include a head-yaw component as well as the components required by
     * {@code EntityIntelligentImpl}.
     */
    public EntityIntelligentMobImpl(
            EntityInitInfo initInfo,
            List<ComponentProvider<? extends Component>> componentProviders
    ) {
        super(initInfo, componentProviders);
    }
}
