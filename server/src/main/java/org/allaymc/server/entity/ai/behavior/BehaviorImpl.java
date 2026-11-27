package org.allaymc.server.entity.ai.behavior;

import lombok.Getter;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.behavior.BehaviorEvaluator;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;

import java.util.Arrays;
import java.util.Set;

/**
 * {@code BehaviorImpl} pairs one evaluator with one executor and exposes
 * immutable scheduling metadata. Evaluation delegates to {@code evaluator},
 * while execution and lifecycle callbacks delegate to {@code executor}; the
 * constructor and builder retain both collaborators without validation or
 * copying. Its immutable control claims let the behavior group arbitrate shared
 * movement, look, target, and jump resources without inspecting executor types.
 *
 * <p>
 * The legacy constructors preserve priority-only arbitration, while the
 * controls constructor opts in even when its set is empty. The builder tracks
 * whether {@code controls} was called so a no-claim behavior can intentionally
 * run concurrently without being confused with an unmigrated legacy behavior.
 * A nonempty set is copied once and exposed immutably, so active ownership does
 * not change if a caller later mutates its input collection or reuses the builder.
 *
 * @author daoge_cmd
 */
@Getter
public class BehaviorImpl extends AbstractBehavior {

    /**
     * Retained behavior execution delegate.
     */
    protected final BehaviorExecutor executor;
    /**
     * Retained behavior eligibility delegate.
     */
    protected final BehaviorEvaluator evaluator;
    /**
     * Ordinary scheduler priority value.
     */
    protected final int priority;
    /**
     * Composite random selection weight.
     */
    protected final int weight;
    /**
     * Eligibility check interval in ticks.
     */
    protected final int period;
    /**
     * Exclusive scheduler resources owned during active execution.
     */
    protected final Set<BehaviorControl> controls;

    /**
     * {@code controlArbitrationEnabled} distinguishes an explicit empty claim
     * set from legacy behavior that has not opted into resource arbitration.
     */
    protected final boolean controlArbitrationEnabled;

    /**
     * Creates a behavior retaining the supplied delegates and scheduling
     * values. This constructor performs no validation; callers must supply
     * usable delegates and scheduling metadata accepted by their behavior group
     * or composite.
     */
    public BehaviorImpl(BehaviorExecutor executor, BehaviorEvaluator evaluator, int priority, int weight, int period) {
        this(executor, evaluator, priority, weight, period, Set.of(), false);
    }

    /**
     * Creates a behavior with explicit exclusive controls for scheduler
     * conflict resolution. Evaluator and executor references are retained
     * directly, while controls are copied into an immutable set. An empty set
     * still opts into control arbitration, allowing the scheduler to distinguish
     * intentional independence from an omitted legacy declaration. Missing
     * delegates remain the caller's responsibility.
     */
    public BehaviorImpl(
            BehaviorExecutor executor,
            BehaviorEvaluator evaluator,
            int priority,
            int weight,
            int period,
            Set<BehaviorControl> controls
    ) {
        this(executor, evaluator, priority, weight, period, controls, true);
    }

    /**
     * Creates a behavior with the supplied arbitration mode and immutable
     * claims. The private legacy path preserves old constructor semantics, while
     * the explicit builder path opts into resource arbitration even for an empty
     * set. Keeping that distinction in one stored flag prevents later scheduling
     * from inferring intent from claim count; otherwise no-claim built-ins would
     * be mistaken for legacy behaviors and would block independent lower-
     * priority work.
     */
    private BehaviorImpl(
            BehaviorExecutor executor,
            BehaviorEvaluator evaluator,
            int priority,
            int weight,
            int period,
            Set<BehaviorControl> controls,
            boolean controlArbitrationEnabled
    ) {
        this.executor = executor;
        this.evaluator = evaluator;
        this.priority = priority;
        this.weight = weight;
        this.period = period;
        this.controls = Set.copyOf(controls);
        this.controlArbitrationEnabled = controlArbitrationEnabled;
    }

    /**
     * Creates a behavior with the supplied weight and a one-tick evaluation
     * interval. The constructor retains the delegates directly and leaves
     * validation to their consumers during later use.
     */
    public BehaviorImpl(BehaviorExecutor executor, BehaviorEvaluator evaluator, int priority, int weight) {
        this(executor, evaluator, priority, weight, 1);
    }

    /**
     * Creates a behavior with unit weight and a one-tick evaluation interval.
     * The constructor retains both delegates directly and preserves the
     * supplied priority for ordinary scheduling or composite selection.
     */
    public BehaviorImpl(BehaviorExecutor executor, BehaviorEvaluator evaluator, int priority) {
        this(executor, evaluator, priority, 1, 1);
    }

    /**
     * Returns a fresh builder for configuring a delegated AI behavior.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns whether the retained evaluator accepts the supplied intelligent
     * entity.
     */
    @Override
    public boolean evaluate(EntityIntelligent entity) {
        return evaluator.evaluate(entity);
    }

    /**
     * Returns whether the retained executor should continue for this entity.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        return executor.execute(entity);
    }

    /**
     * Forwards interruption cleanup to the executor for the supplied entity.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        executor.onInterrupt(entity);
    }

    /**
     * Forwards behavior activation to the executor for the supplied entity.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        executor.onStart(entity);
    }

    /**
     * Forwards normal completion to the executor for the supplied entity.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        executor.onStop(entity);
    }

    /**
     * Returns whether construction explicitly enabled resource arbitration.
     * Empty claims remain opted in, so unrelated ordinary behaviors may run
     * concurrently instead of triggering the legacy global priority rule.
     */
    @Override
    public boolean usesControlArbitration() {
        return controlArbitrationEnabled;
    }

    /**
     * {@code Builder} collects delegates and scheduling metadata for a {@code
     * BehaviorImpl}.
     */
    public static class Builder {
        /**
         * Selected behavior execution delegate.
         */
        private BehaviorExecutor executor;
        /**
         * Selected behavior eligibility delegate.
         */
        private BehaviorEvaluator evaluator;
        /**
         * Selected ordinary scheduler priority.
         */
        private int priority;
        /**
         * Selected composite random weight.
         */
        private int weight = 1;
        /**
         * Selected evaluation interval in ticks.
         */
        private int period = 1;
        /**
         * A null value means no controls call was made; an empty set means
         * explicit arbitration with no exclusive resource claims.
         */
        private Set<BehaviorControl> controls;

        /**
         * Stores the execution delegate and returns this mutable behavior
         * builder.
         */
        public Builder executor(BehaviorExecutor executor) {
            this.executor = executor;
            return this;
        }

        /**
         * Stores the eligibility delegate and returns this mutable behavior
         * builder.
         */
        public Builder evaluator(BehaviorEvaluator evaluator) {
            this.evaluator = evaluator;
            return this;
        }

        /**
         * Stores the scheduling priority and returns this mutable behavior
         * builder.
         */
        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        /**
         * Stores the selection weight and returns this mutable behavior
         * builder.
         */
        public Builder weight(int weight) {
            this.weight = weight;
            return this;
        }

        /**
         * Stores the evaluation interval and returns this mutable behavior
         * builder.
         */
        public Builder period(int period) {
            this.period = period;
            return this;
        }

        /**
         * Stores the exclusive controls claimed by the configured behavior.
         * Repeated controls collapse into one claim, and calling this method
         * without arguments explicitly opts into arbitration with no exclusive
         * claims. The built behavior retains an immutable copy, so later builder
         * changes cannot alter active ownership.
         */
        public Builder controls(BehaviorControl... controls) {
            this.controls = Set.copyOf(Arrays.asList(controls));
            return this;
        }

        /**
         * Creates a behavior from the currently collected values without
         * validation. Unspecified delegates remain {@code null}, priority
         * defaults to zero, weight and evaluation period each default to one,
         * and an omitted controls call preserves legacy arbitration.
         */
        public BehaviorImpl build() {
            if (controls == null) {
                return new BehaviorImpl(executor, evaluator, priority, weight, period);
            }
            return new BehaviorImpl(executor, evaluator, priority, weight, period, controls);
        }
    }
}
