package org.allaymc.server.entity.component;

import lombok.Getter;
import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.component.EntityBabyComponent;
import org.allaymc.api.entity.component.EntityBaseComponent;
import org.allaymc.api.eventbus.EventHandler;
import org.allaymc.server.component.annotation.ComponentObject;
import org.allaymc.server.component.annotation.Dependency;
import org.allaymc.server.entity.component.event.CEntityLoadNBTEvent;
import org.allaymc.server.entity.component.event.CEntitySaveNBTEvent;

/**
 * {@code EntityBabyComponentImpl} stores an entity's baby flag and keeps its
 * collision and rendered scale synchronized with that form. NBT loading
 * restores the matching scale before spawn, while {@code setBaby} broadcasts
 * explicit form changes to current viewers.
 *
 * @author daoge_cmd
 */
public class EntityBabyComponentImpl implements EntityBabyComponent {


    /**
     * {@code TAG_IS_BABY} names the boolean NBT entry shared by the load and
     * save handlers for the entity's baby-state flag.
     */
    protected static final String TAG_IS_BABY = "IsBaby";

    /**
     * Entity receiving this baby-state component.
     */
    @ComponentObject
    protected Entity thisEntity;
    /**
     * Base component applying scale and state broadcasts.
     */
    @Dependency
    protected EntityBaseComponent baseComponent;

    /**
     * {@code baby} records the current baby form and starts as {@code false}.
     * Loading restores its scale before spawn, while {@code setBaby} also
     * broadcasts explicit changes.
     */
    @Getter
    protected boolean baby;

    /**
     * Sets baby state, selects half or full scale, and broadcasts state. The
     * supplied value always triggers the scale update and broadcast, even when
     * the stored flag already matches the requested form.
     */
    @Override
    public void setBaby(boolean baby) {
        this.baby = baby;
        baseComponent.setScale(baby ? 0.5 : 1.0);
        baseComponent.broadcastState();
    }

    /**
     * Writes the current baby flag as a boolean NBT entry.
     */
    @EventHandler
    protected void onSaveNBT(CEntitySaveNBTEvent event) {
        event.getNbt().putBoolean(TAG_IS_BABY, baby);
    }

    /**
     * Restores a present boolean baby flag and synchronizes its physical and
     * rendered scale before the entity is spawned. The listener leaves the
     * current state unchanged when the entry is absent or has another NBT type.
     */
    @EventHandler
    protected void onLoadNBT(CEntityLoadNBTEvent event) {
        event.getNbt().listenForBoolean(TAG_IS_BABY, v -> {
            this.baby = v;
            baseComponent.setScale(v ? 0.5 : 1.0);
        });
    }
}
