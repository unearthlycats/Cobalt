package org.allaymc.api.entity.ai.behaviorgroup;

import org.allaymc.api.entity.ai.behavior.Behavior;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.route.RouteFinder;
import org.allaymc.api.entity.ai.sensor.Sensor;

import java.util.Objects;
import java.util.Set;

/**
 * {@code BehaviorGroup} coordinates the behaviors, sensors, controllers,
 * routing, and shared memories that drive one entity's AI. Implementations
 * expose these components and provide a deferred action queue for work requiring
 * the sequential entity tick. Sensors prepare observations before scheduling,
 * behaviors publish intent, and controllers apply the resulting movement and
 * orientation state.
 *
 * <p>
 * Explicit behavior controls arbitrate ownership across core and ordinary
 * behaviors, allowing independent responsibilities to progress together while
 * preventing conflicting writers from running at once. Controllers can query
 * active claims during the same AI tick to defer work such as obstacle jumping
 * when a species behavior owns that resource. Implementations without ownership
 * tracking retain the default false result, so callers must treat it as the
 * absence of a reported claim rather than proof that no other code writes the
 * control. Deferred actions preserve sequential world-mutation ordering.
 *
 * @author daoge_cmd
 */
public interface BehaviorGroup {

    /**
     * Returns the configured core behaviors considered independently of
     * ordinary priority selection.
     */
    Set<Behavior> getCoreBehaviors();

    /**
     * Returns the configured ordinary behaviors considered by priority during
     * AI scheduling.
     */
    Set<Behavior> getBehaviors();

    /**
     * Returns the configured sensors that gather observations before behavior
     * evaluation begins.
     */
    Set<Sensor> getSensors();

    /**
     * Returns the configured controllers that apply the movement and
     * orientation memories.
     */
    Set<Controller> getControllers();

    /**
     * Returns the configured route finder, or {@code null} when routing is
     * disabled. Movement controllers may still operate from direction memories
     * supplied directly by behaviors or other callers.
     */
    RouteFinder getRouteFinder();

    /**
     * Returns the shared memory storage used by this group.
     */
    MemoryStorage getMemoryStorage();

    /**
     * Returns whether a currently running behavior declares the supplied
     * control. Call this during the AI tick after behavior evaluation;
     * implementations without ownership tracking may retain {@code false},
     * which only means that no claim was reported.
     *
     * @param control control whose active claim is queried; must not be {@code null}
     * @throws NullPointerException if {@code control} is {@code null}
     */
    default boolean hasActiveControlClaim(BehaviorControl control) {
        Objects.requireNonNull(control, "control");
        return false;
    }

    /**
     * Returns whether the group has a pending route refresh request.
     */
    boolean isRouteUpdateRequired();

    /**
     * Sets whether a route refresh is pending. A true value invalidates the
     * current path before a later AI tick searches again when a move target and
     * route finder exist. False clears an unsubmitted request but does not
     * cancel submitted work.
     */
    void setRouteUpdateRequired(boolean routeUpdateRequired);

    /**
     * Queues work for the sequential entity tick after parallel AI processing.
     * Callers use this queue for world mutations requiring sequential execution
     * and must coordinate access with the tick lifecycle. Actions should be
     * non-{@code null}; the default implementation stops its current drain at a
     * {@code null} entry.
     */
    void addSyncedAction(Runnable action);
}
