package org.allaymc.server.entity.impl;

import lombok.Getter;
import lombok.experimental.Delegate;
import org.allaymc.api.component.Component;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.server.component.ComponentProvider;

import java.util.List;

/**
 * {@code EntityHumanLikeIntelligentMobImpl} exposes equipment containers alongside the shared intelligent-mob
 * contract for entity classes whose spawn path synchronizes held items and armor. Its component delegate lets the
 * entity object satisfy {@code EntityContainerHolderComponent}, while {@code ComponentBlueprint} binds that delegate
 * to the per-entity holder component.
 *
 * <p>
 * {@code EntityHumanLikeBaseComponentImpl.spawnTo} calls viewer equipment methods with the entity itself, so a holder
 * present only in the component array is insufficient at runtime. This base keeps that public interface on entities
 * that opt into humanlike equipment without imposing inventory storage on every intelligent mob. Its blueprint must
 * provide an assignable container-holder component; component initialization wires the delegate before entity creation
 * returns, and a missing provider fails construction instead of leaving equipment presentation partially supported.
 */
public abstract class EntityHumanLikeIntelligentMobImpl extends EntityIntelligentMobImpl
        implements EntityContainerHolderComponent {

    /**
     * Wired equipment-container component used by typed entity methods.
     */
    @Getter
    @Delegate
    private EntityContainerHolderComponent containerHolderComponent;

    /**
     * Creates an unwired equipment-capable intelligent mob for blueprint construction.
     */
    protected EntityHumanLikeIntelligentMobImpl() {
        super();
    }

    /**
     * Creates an equipment-capable intelligent mob from entity data and component providers. The supplied providers
     * must include a container-holder component so blueprint wiring can delegate the public inventory contract.
     *
     * @param initInfo entity initialization data
     * @param componentProviders ordered component providers
     */
    protected EntityHumanLikeIntelligentMobImpl(
            EntityInitInfo initInfo,
            List<ComponentProvider<? extends Component>> componentProviders
    ) {
        super(initInfo, componentProviders);
    }
}
