package org.allaymc.server.entity.component;

import org.allaymc.api.container.Container;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.component.EntityContainerHolderComponent;
import org.allaymc.api.eventbus.EventHandler;
import org.allaymc.api.item.interfaces.ItemAirStack;
import org.allaymc.api.world.gamerule.GameRule;
import org.allaymc.server.component.annotation.ComponentObject;
import org.allaymc.server.container.impl.BaseContainerHolder;
import org.allaymc.server.entity.component.event.CEntityGetDropEvent;

/**
 * {@code EntityContainerHolderComponentImpl} exposes entity inventories and
 * contributes their contents to internal drop collection. Its injected owner
 * belongs to each holder instance, so game-rule checks use the world of the
 * entity whose inventory is being processed.
 *
 * <p>
 * Drop handling removes container viewers before transferring non-air item
 * references, and it clears slots only when the entity-drop game rule permits
 * inventory drops. This ordering keeps viewer cleanup independent from the
 * rule-controlled transfer while avoiding one entity's world context leaking
 * into another holder.
 *
 * @author daoge_cmd
 */
public class EntityContainerHolderComponentImpl extends BaseContainerHolder implements EntityContainerHolderComponent {


    /**
     * Injected owning entity used to read its world's entity-drop game rule.
     * Each holder instance receives its own reference during blueprint wiring.
     */
    @ComponentObject
    protected Entity thisEntity;

    /**
     * Creates an inventory holder and registers the supplied container
     * instances by type. Containers remain shared with their callers, and
     * duplicate container types are rejected by the base holder during
     * registration.
     */
    public EntityContainerHolderComponentImpl(Container... containers) {
        super(containers);
    }

    /**
     * Removes all container viewers and contributes held non-air item
     * references to the event's drop list. Enabled entity drops also clear the
     * source slots; disabled drops leave the contents intact after viewers are
     * removed.
     */
    @EventHandler
    protected void onGetDrop(CEntityGetDropEvent event) {
        for (var container : getContainers().values()) {
            container.removeAllViewers();
            if (!canDropItemInContainers()) {
                continue;
            }

            for (var itemStack : container.getItemStacks()) {
                if (itemStack != ItemAirStack.AIR_STACK) {
                    event.getDrops().add(itemStack);
                }
            }
            // Transfer the item references before clearing their source slots so
            // later death processing still owns the collected drops.
            container.clearAllSlots();
        }
    }

    /**
     * Returns the entity-drop game rule from the injected owner's world.
     * Blueprint initialization assigns this holder's owner before event
     * handlers can process or discard its containers.
     */
    protected boolean canDropItemInContainers() {
        return thisEntity.getWorld().getWorldData().getGameRuleValue(GameRule.DO_ENTITY_DROPS);
    }
}
