package org.allaymc.server.entity.impl;

import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.interfaces.EntityPhantom;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityPhantomIntelligentImpl} gives the public Phantom entity type the
 * AI, physics, living, and tick contracts required for active 3D movement. The
 * implementation retains {@link EntityPhantom}'s undead contract and inherits
 * the ordinary component-backed intelligent entity behavior.
 *
 * <p>
 * The entity type supplies a fresh living component, gravity-free flight
 * physics, head rotation, parallel ticking, and a species-specific behavior
 * group. These constructors preserve the standard component blueprint
 * lifecycle, allowing the generated intelligent superclass to inject those
 * providers while the public type remains {@code EntityPhantom}.
 */
public class EntityPhantomIntelligentImpl extends EntityIntelligentMobImpl implements EntityPhantom {

    /**
     * Creates an uninitialized Phantom for component-blueprint construction.
     */
    public EntityPhantomIntelligentImpl() {
        super();
    }

    /**
     * Creates a Phantom from its spawn data and independently owned providers.
     *
     * @param initInfo initial dimension, position, and persisted entity data
     * @param componentProviders providers supplying this entity's runtime components
     */
    public EntityPhantomIntelligentImpl(
            EntityInitInfo initInfo,
            List<ComponentProvider<? extends Component>> componentProviders
    ) {
        super(initInfo, componentProviders);
    }
}
