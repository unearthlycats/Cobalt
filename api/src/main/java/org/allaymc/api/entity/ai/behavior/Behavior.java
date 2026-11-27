package org.allaymc.api.entity.ai.behavior;

import java.util.Set;

/**
 * {@code Behavior} combines eligibility checks, tick execution, and scheduling
 * metadata for an entity's AI. Behavior groups use larger priorities to select
 * ordinary behaviors, while composite behaviors can use weights to choose
 * between eligible children. The stored state records activation separately
 * from executor return values.
 *
 * <p>
 * A behavior can opt into exclusive-control arbitration by declaring the
 * resources it owns while active. Two opted-in behaviors conflict only when
 * their claims overlap, so independent work can run concurrently regardless
 * of priority. The default methods preserve legacy scheduling for existing
 * implementations; a behavior with no claims must explicitly opt in when it
 * should run independently of priority-based legacy behaviors.
 *
 * @author daoge_cmd
 */
public interface Behavior extends BehaviorExecutor, BehaviorEvaluator {

    /**
     * Returns this behavior's scheduling priority. Larger values take
     * precedence for overlapping explicit controls; legacy ordinary behaviors
     * also use priority-only conflicts when either participant has not opted in.
     * Independent opted-in behaviors may run together at different priorities.
     */
    int getPriority();

    /**
     * Returns the weight used by composites for random child selection. The
     * ordinary behavior group does not use this value; weighted selection
     * requires a positive total among eligible children.
     */
    int getWeight();

    /**
     * Returns the number of group ticks between eligibility checks. Running
     * behaviors are not re-evaluated by the default group, and values no
     * greater than one allow evaluation every tick.
     */
    int getPeriod();

    /**
     * Returns the exclusive AI controls claimed while this behavior is active.
     * An empty set means this behavior owns no exclusive resource. Override
     * {@code usesControlArbitration} as well when that empty claim is intentional,
     * because the default treats empty claims as legacy scheduling.
     */
    default Set<BehaviorControl> getControls() {
        return Set.of();
    }

    /**
     * Returns whether this behavior opts into control-based arbitration. A
     * nonempty control set opts in by default; implementations with no claims
     * must override this method to distinguish independence from legacy scheduling.
     */
    default boolean usesControlArbitration() {
        return !getControls().isEmpty();
    }

    /**
     * Returns the activation state currently stored for this behavior.
     */
    BehaviorState getBehaviorState();

    /**
     * Stores the activation state supplied by the behavior scheduler.
     */
    void setBehaviorState(BehaviorState behaviorState);
}
