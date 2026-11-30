package org.allaymc.server.entity.ai.behaviorgroup;

import lombok.Builder;
import lombok.Getter;
import lombok.Singular;
import org.allaymc.api.entity.ai.behavior.Behavior;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.behavior.BehaviorState;
import org.allaymc.api.entity.ai.behaviorgroup.BehaviorGroup;
import org.allaymc.api.entity.ai.controller.Controller;
import org.allaymc.api.entity.ai.memory.MemoryStorage;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.route.Node;
import org.allaymc.api.entity.ai.route.RouteFinder;
import org.allaymc.api.entity.ai.sensor.Sensor;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.server.Server;
import org.allaymc.server.entity.ai.memory.MemoryStorageImpl;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.*;

/**
 * {@code BehaviorGroupImpl} coordinates sensing, behavior activation,
 * execution, routing, and controllers for one intelligent entity. Core
 * behaviors and ordinary behaviors may coexist when their declared controls do
 * not overlap. A strictly higher-priority behavior interrupts only conflicting
 * work; equal-priority conflicts retain the earlier active behavior. Ordinary
 * behaviors that have not opted into control arbitration retain legacy
 * priority-only arbitration, while explicit empty claims remain independent.
 *
 * <p>
 * AI processing queues sequential world work in {@code syncedActions}, which
 * the entity component drains during its sequential tick. Route searches run in
 * the server's virtual thread pool, while AI ticks consume published nodes and
 * advance movement segments before controllers run. Each published route is
 * tied to the move-target reference and a coordinate snapshot; a changed
 * target or explicit refresh discards old nodes before controllers can follow
 * them, while valid paths remain in use until exhausted.
 *
 * <p>
 * An asynchronous result must still match the captured target reference,
 * coordinates, and route generation before publication. This prevents a slow
 * search for an interrupted behavior from replacing a newer decision, including
 * when both destinations have equal coordinates. The generation and route
 * publication fields coordinate this specific search lifecycle, not arbitrary
 * concurrent access to all group state; callers must preserve entity tick
 * phase ordering and use {@code syncedActions} for sequential world work.
 *
 * @author daoge_cmd
 */
@Builder
public class BehaviorGroupImpl implements BehaviorGroup {

    /**
     * {@code INACTIVE_ROUTE_MULTIPLIER} lengthens empty-route retry delays for
     * inactive entities, reducing repeated failed searches.
     */
    protected static final int INACTIVE_ROUTE_MULTIPLIER = 4;
    /**
     * {@code ROUTE_RETRY_CYCLE} limits failed route searches to one attempt
     * per interval. Active and inactive entities scale this interval according
     * to their activity state.
     */
    protected static final int ROUTE_RETRY_CYCLE = 20;
    /**
     * {@code ROUTE_RETRY_BACKOFF_MAX_LEVEL} caps failed-search delay at four
     * active retry cycles before a target change or successful route resets it.
     */
    protected static final int ROUTE_RETRY_BACKOFF_MAX_LEVEL = 2;

    /**
     * Core behavior configuration set.
     */
    @Singular
    @Getter
    protected final Set<Behavior> coreBehaviors;

    /**
     * Ordinary behavior configuration set.
     */
    @Singular
    @Getter
    protected final Set<Behavior> behaviors;

    /**
     * Observation sensor configuration set.
     */
    @Singular
    @Getter
    protected final Set<Sensor> sensors;

    /**
     * Movement controller configuration set.
     */
    @Singular
    @Getter
    protected final Set<Controller> controllers;

    /**
     * Configured asynchronous route searcher.
     */
    @Getter
    protected final RouteFinder routeFinder;

    /**
     * {@code routeUpdateRequired} requests the next available search.
     * Submission clears the flag; requests raised while a search runs remain
     * pending for a later tick and invalidate its current movement segment.
     */
    @Getter
    protected boolean routeUpdateRequired;
    /**
     * A caller-requested refresh invalidates the current path before another
     * controller can follow its segment.
     */
    protected transient boolean routeResetRequested;
    /**
     * {@code routeFinding} marks an outstanding search and is cleared in its
     * {@code finally} block. Other route state is not guarded by an equivalent
     * synchronization protocol.
     */
    protected volatile boolean routeFinding;

    // route holds published search nodes and nodeIndex identifies the next node.
    // Search completion replaces route and resets nodeIndex while AI ticks consume them.
    /**
     * Latest published route nodes.
     */
    protected transient volatile List<Node> route;
    /**
     * Next unconsumed route index.
     */
    protected transient volatile int nodeIndex;
    /**
     * Counts ticks since the most recent failed or empty route search.
     * It prevents unreachable destinations from submitting an asynchronous
     * A* search on every AI tick.
     */
    protected transient volatile int routeRetryTick;
    /**
     * Consecutive empty route results for the current target, capped by
     * {@code ROUTE_RETRY_BACKOFF_MAX_LEVEL}.
     */
    protected transient volatile int routeRetryFailures;
    /**
     * Target coordinates captured for the latest asynchronous search.
     * Completion also checks target identity and {@code routeSearchGeneration}
     * before publishing nodes, rejecting work invalidated by a newer decision.
     */
    protected transient volatile Vector3dc routeSearchTarget;
    /**
     * {@code routeTargetReference} identifies the target object associated with the cached route.
     * A new reference invalidates route nodes even when its coordinates equal a previous behavior's destination.
     */
    protected transient Vector3dc routeTargetReference;
    /**
     * Coordinate snapshot associated with the cached route.
     */
    protected transient Vector3dc routeTargetSnapshot;
    /**
     * {@code routeSearchGeneration} advances when a target change invalidates cached nodes or an outstanding search.
     * Search workers compare their captured value before publication; the volatile read also makes invalidation visible
     * across AI and virtual-thread execution contexts.
     */
    protected transient volatile long routeSearchGeneration;

    /**
     * {@code memoryStorage} shares observations and control inputs across this
     * group's components. The builder creates a fresh {@code MemoryStorageImpl}
     * unless a caller supplies storage explicitly.
     */
    @Builder.Default
    @Getter
    protected MemoryStorage memoryStorage = new MemoryStorageImpl();

    // Period counters follow configured behavior order so equal-priority
    // candidates receive stable control arbitration across AI ticks.
    /**
     * {@code orderedSensors}, {@code orderedCoreBehaviors}, and {@code orderedBehaviors} snapshot the configured sets
     * once at binding, so one AI tick walks stable indices instead of hashing behavior objects. They are non-null only
     * after {@code initPeriodCounters} has run for the bound entity.
     */
    protected transient Sensor[] orderedSensors;
    /**
     * Configurations ordered for evaluation; ordinary behaviors use descending priority with insertion order
     * breaking ties, which fixes the equal-priority arbitration order once instead of sorting on every tick.
     */
    protected transient Behavior[] orderedCoreBehaviors, orderedBehaviors;
    /**
     * Per-sensor elapsed group ticks indexed in parallel with {@code orderedSensors}; primitive counters avoid a
     * boxed {@code Integer} replacement for every sensor on every AI tick.
     */
    protected transient int[] sensorPeriodCounters;
    /**
     * Evaluation counters indexed in parallel with their ordered behavior arrays.
     */
    protected transient int[] coreBehaviorPeriodCounters, behaviorPeriodCounters;
    // Both running sets record scheduler ownership. Claims arbitrate across them,
    // and termination removes membership even when lifecycle cleanup fails.
    /**
     * Currently executing core behaviors.
     */
    protected transient Set<Behavior> runningCoreBehaviors;
    /**
     * Currently executing ordinary behaviors.
     */
    protected transient Set<Behavior> runningBehaviors;
    /**
     * Reusable snapshot buffer for one execution pass. Its length is the larger configured behavior count, so it can
     * always hold every member of either running set without allocating an array per AI tick. It is only valid inside
     * one {@code tickRunningBehaviors} call, which clears the entries it used.
     */
    protected transient Behavior[] tickSnapshot;

    /**
     * {@code entity} identifies the single intelligent entity bound to this
     * group. {@code setEntity} allows idempotent binding to this reference but
     * rejects a different entity after initialization.
     */
    protected transient EntityIntelligent entity;

    /**
     * {@code syncedActions} retains deferred sequential work in insertion
     * order. Parallel and sequential tick phases must coordinate access because
     * the underlying {@code LinkedList} is not synchronized.
     */
    protected final Queue<Runnable> syncedActions = new LinkedList<>();

    /**
     * Returns whether either active behavior set declares the supplied control.
     * The query is used during the same AI tick after behavior execution, so
     * controllers can yield only to claims that remain active for that tick.
     *
     * @throws NullPointerException if {@code control} is {@code null}
     */
    @Override
    public boolean hasActiveControlClaim(BehaviorControl control) {
        Objects.requireNonNull(control, "control");
        return containsControlClaim(runningCoreBehaviors, control)
                || containsControlClaim(runningBehaviors, control);
    }

    /**
     * Searches one active set without allocating a combined behavior snapshot.
     */
    private static boolean containsControlClaim(Set<Behavior> behaviors, BehaviorControl control) {
        if (behaviors == null) {
            return false;
        }
        for (var behavior : behaviors) {
            if (behavior.getControls().contains(control)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Binds this group to one entity and initializes fresh period counters.
     * Rebinding the same entity is a no-op; binding a different entity after
     * initialization throws {@link IllegalStateException} rather than dropping
     * active behaviors without lifecycle cleanup. Callers must create one group
     * per entity and must not share group instances.
     */
    public void setEntity(EntityIntelligent entity) {
        if (this.entity == entity) {
            return;
        }
        if (this.entity != null) {
            throw new IllegalStateException("BehaviorGroupImpl is already bound to another entity");
        }
        this.entity = entity;
        initPeriodCounters();
    }

    /**
     * Queues an action for a later sequential entity tick. Callers must obey
     * the parallel-to-sequential tick handoff because this queue provides no
     * synchronization for unrelated producers or consumers. A queued {@code
     * null} ends the current drain without running later entries during that
     * invocation.
     */
    public void addSyncedAction(Runnable action) {
        syncedActions.offer(action);
    }

    /**
     * Runs queued actions in order during the sequential entity tick. An action
     * is removed before invocation; if it throws, remaining actions stay queued
     * and the failure propagates. A queued {@code null} is removed and ends
     * that drain.
     */
    public void processSyncedActions() {
        Runnable action;
        while ((action = syncedActions.poll()) != null) {
            action.run();
        }
    }

    /**
     * Processes one AI tick for the assigned entity, returning immediately
     * before assignment. Sensors run before behavior evaluation, and newly
     * started behaviors execute during this same tick. Core and ordinary
     * behaviors maintain separate running sets.
     *
     * <p>
     * Execution may replace movement memories before {@code updateRoute}
     * prepares the current segment. Controllers then consume that segment and
     * other memories, so their order follows behavior execution and waypoint
     * advancement. Sequential world actions are queued rather than drained
     * here; the entity component invokes {@code processSyncedActions} in its
     * sequential phase.
     */
    public void tick() {
        if (entity == null) {
            return;
        }

        collectSensorData(entity);
        evaluateCoreBehaviors(entity);
        evaluateBehaviors(entity);
        tickRunningCoreBehaviors(entity);
        tickRunningBehaviors(entity);
        updateRoute(entity);
        applyController(entity);
    }

    /**
     * Resets sensor and behavior timers and creates empty running sets. The base
     * implementation calls this during the group's first entity binding, before
     * any behavior can start; callers must not use it to reset an active group.
     */
    protected void initPeriodCounters() {
        routeRetryTick = 0;
        routeRetryFailures = 0;
        orderedSensors = sensors.toArray(new Sensor[0]);
        sensorPeriodCounters = new int[orderedSensors.length];
        orderedCoreBehaviors = coreBehaviors.toArray(new Behavior[0]);
        coreBehaviorPeriodCounters = new int[orderedCoreBehaviors.length];
        orderedBehaviors = orderedByPriorityDescending(behaviors);
        behaviorPeriodCounters = new int[orderedBehaviors.length];
        tickSnapshot = new Behavior[Math.max(orderedCoreBehaviors.length, orderedBehaviors.length)];
        runningCoreBehaviors = new LinkedHashSet<>();
        runningBehaviors = new LinkedHashSet<>();
    }

    /**
     * Returns the supplied behaviors in the order the scheduler evaluates them: descending priority, with the
     * configured insertion order breaking ties. Sorting once here replaces a per-tick sort of the eligible candidates
     * and preserves the documented tie-break rule, because the sort is stable and the input order is the configured
     * order.
     */
    private static Behavior[] orderedByPriorityDescending(Set<Behavior> behaviors) {
        var ordered = behaviors.toArray(new Behavior[0]);
        Arrays.sort(ordered, Comparator.comparingInt(Behavior::getPriority).reversed());
        return ordered;
    }

    /**
     * Collects observations for sensors whose periods have elapsed.
     * Uninitialized counters skip sensing; each due sensor resets its counter
     * after invocation, while nonpositive periods permit sensing on every group
     * tick.
     */
    protected void collectSensorData(EntityIntelligent entity) {
        if (sensorPeriodCounters == null) return;
        for (int index = 0; index < orderedSensors.length; index++) {
            var sensor = orderedSensors[index];
            int counter = sensorPeriodCounters[index] + 1;
            if (counter >= sensor.getPeriod()) {
                sensor.sense(entity);
                counter = 0;
            }
            sensorPeriodCounters[index] = counter;
        }
    }

    /**
     * Starts due eligible core behaviors while respecting control claims from
     * every active behavior. Running core behaviors are skipped without
     * advancing their evaluation counters, and higher-priority conflicting
     * work may interrupt an active core behavior before replacement activation.
     *
     * <p>
     * Core behaviors retain their independent configured set, but their declared
     * resources participate in the same arbitration as ordinary behaviors.
     * This lets an ambient core task yield its look or movement claim without
     * making unrelated core tasks compete. A blocked candidate keeps its period
     * reset and is reconsidered on its next configured evaluation interval.
     */
    protected void evaluateCoreBehaviors(EntityIntelligent entity) {
        if (coreBehaviorPeriodCounters == null) return;
        for (int index = 0; index < orderedCoreBehaviors.length; index++) {
            var behavior = orderedCoreBehaviors[index];
            if (runningCoreBehaviors.contains(behavior)) continue;
            int counter = coreBehaviorPeriodCounters[index] + 1;
            if (counter < behavior.getPeriod()) {
                coreBehaviorPeriodCounters[index] = counter;
                continue;
            }
            coreBehaviorPeriodCounters[index] = 0;
            if (behavior.evaluate(entity)) {
                tryStartBehavior(entity, behavior, runningCoreBehaviors);
            }
        }
    }

    /**
     * Starts due eligible ordinary behaviors in descending priority order.
     * Timers advance only for stopped behaviors; each due evaluation resets its
     * timer even when eligibility fails. Opted-in behaviors can coexist when
     * their claims do not overlap; legacy priority conflicts remain between
     * ordinary behaviors whenever either participant has not opted in.
     * Conflicts are resolved against active work and candidates selected earlier
     * in this pass.
     *
     * <p>
     * Configured iteration order breaks equal-priority ties. A candidate may
     * interrupt only lower-priority behaviors that claim one of the same
     * controls; unrelated lower-priority work remains active. The group does
     * not use behavior weights in this selection.
     */
    protected void evaluateBehaviors(EntityIntelligent entity) {
        if (behaviorPeriodCounters == null) return;
        for (int index = 0; index < orderedBehaviors.length; index++) {
            var behavior = orderedBehaviors[index];
            if (runningBehaviors.contains(behavior)) continue;
            int counter = behaviorPeriodCounters[index] + 1;
            if (counter < behavior.getPeriod()) {
                behaviorPeriodCounters[index] = counter;
                continue;
            }
            behaviorPeriodCounters[index] = 0;
            if (!behavior.evaluate(entity)) continue;
            // Starting immediately is equivalent to the former collect-sort-start pass because orderedBehaviors is
            // already in descending priority with configured order breaking ties, and tryStartBehavior compares each
            // candidate against work that earlier iterations of this same loop already activated.
            tryStartBehavior(entity, behavior, runningBehaviors);
        }
    }

    /**
     * Starts one behavior after resolving every overlapping active control.
     * The method first inspects all active owners, so it never interrupts one
     * lower-priority behavior before discovering a different equal- or higher-
     * priority owner that must block the candidate.
     *
     * <p>
     * A strictly higher-priority candidate interrupts every conflicting lower
     * owner before its own start callback runs; callbacks can therefore release
     * shared memories before replacement setup publishes new intent. Equal-
     * priority conflicts preserve the current owner, while independent claims
     * remain concurrent. Legacy ordinary behaviors retain global priority
     * conflicts whenever either participant has not opted into control
     * arbitration. A failed interruption releases that owner before propagating
     * the callback error, and a failed start receives interruption cleanup; any
     * earlier preemptions remain stopped rather than being rolled back.
     */
    protected void tryStartBehavior(
            EntityIntelligent entity,
            Behavior candidate,
            Set<Behavior> destination
    ) {
        boolean ordinaryPass = destination == runningBehaviors;
        // First inspection proves that every conflicting owner is strictly lower priority; only then may the
        // candidate preempt, so a blocked candidate never interrupts one owner before discovering another that holds.
        for (var active : runningCoreBehaviors) {
            if (active != candidate && conflicts(candidate, active, false)
                    && active.getPriority() >= candidate.getPriority()) {
                return;
            }
        }
        for (var active : runningBehaviors) {
            if (active != candidate && conflicts(candidate, active, ordinaryPass)
                    && active.getPriority() >= candidate.getPriority()) {
                return;
            }
        }
        // Conflicts resolved above are all lower priority. The snapshot decouples this loop from the set mutations that
        // interruption callbacks may cause, and no list is allocated when nothing needs preempting.
        boolean coreConflict = false;
        for (var active : runningCoreBehaviors) {
            if (active != candidate && conflicts(candidate, active, false)) {
                coreConflict = true;
                break;
            }
        }
        boolean ordinaryConflict = false;
        if (!coreConflict) {
            for (var active : runningBehaviors) {
                if (active != candidate && conflicts(candidate, active, ordinaryPass)) {
                    ordinaryConflict = true;
                    break;
                }
            }
        }
        if (coreConflict || ordinaryConflict) {
            preemptConflicts(entity, candidate, ordinaryPass);
        }
        try {
            candidate.onStart(entity);
            candidate.setBehaviorState(BehaviorState.ACTIVE);
            destination.add(candidate);
        } catch (RuntimeException | Error failure) {
            terminateBehavior(entity, candidate, true, failure);
            throw failure;
        }
    }

    /**
     * Returns whether a candidate and one active behavior contend for the same scheduler resource. Explicit control
     * claims conflict on any shared claim. Legacy behaviors additionally conflict with every ordinary owner at a
     * different priority, which preserves the original priority-only arbitration for implementations that never opted
     * into control claims; {@code ordinaryPass} restricts that rule to the ordinary candidate pass, matching the
     * scheduler contract that core work is never blocked by a priority difference alone.
     */
    protected boolean conflicts(Behavior candidate, Behavior active, boolean ordinaryPass) {
        if (!Collections.disjoint(candidate.getControls(), active.getControls())) {
            return true;
        }
        return ordinaryPass
                && runningBehaviors.contains(active)
                && (!candidate.usesControlArbitration() || !active.usesControlArbitration())
                && candidate.getPriority() != active.getPriority();
    }

    /**
     * Interrupts every active behavior that conflicts with a candidate already proven to outrank them all.
     * The active sets are copied first because interruption callbacks may start or stop other behaviors; without the
     * copy the loop would observe a concurrently mutated set. A failed interruption propagates after the terminating
     * behavior has released its claims, leaving earlier preemptions stopped rather than restoring them.
     */
    protected void preemptConflicts(EntityIntelligent entity, Behavior candidate, boolean ordinaryPass) {
        var coreSnapshot = runningCoreBehaviors.toArray(new Behavior[0]);
        for (var active : coreSnapshot) {
            if (active != candidate && conflicts(candidate, active, false)) {
                interruptBehavior(entity, active);
            }
        }
        var ordinarySnapshot = runningBehaviors.toArray(new Behavior[0]);
        for (var active : ordinarySnapshot) {
            if (active != candidate && conflicts(candidate, active, ordinaryPass)) {
                interruptBehavior(entity, active);
            }
        }
    }

    /**
     * Routes priority preemption through the shared termination path. The path
     * attempts interruption cleanup and the stopped-state transition before
     * removing membership; callback failures propagate only after both running
     * sets release the behavior, preventing a failed cleanup from retaining its
     * claimed controls.
     */
    protected void interruptBehavior(EntityIntelligent entity, Behavior behavior) {
        terminateBehavior(entity, behavior, true, null);
    }

    /**
     * Executes active core behaviors through the shared failure-safe path.
     * Completed or failed owners are removed even if callbacks throw, and the
     * snapshot permits callbacks to alter scheduler membership without
     * invalidating this pass.
     */
    protected void tickRunningCoreBehaviors(EntityIntelligent entity) {
        tickRunningBehaviors(entity, runningCoreBehaviors);
    }

    /**
     * Executes active ordinary behaviors through the shared failure-safe path.
     * Completed or failed owners are removed even if callbacks throw, and the
     * primary executor failure remains visible when cleanup also fails.
     */
    protected void tickRunningBehaviors(EntityIntelligent entity) {
        tickRunningBehaviors(entity, runningBehaviors);
    }

    /**
     * Executes a stable snapshot of one running set and terminates each behavior
     * after normal completion or an execution failure. A behavior removed by an
     * earlier callback is skipped, and cleanup errors are attached to the
     * original execution error rather than masking it. The snapshot matters
     * because a lifecycle callback may interrupt another owner and mutate the
     * live set during this pass. Removal occurs even when callbacks or state
     * transitions fail, so scheduler membership cannot retain a failed owner.
     */
    private void tickRunningBehaviors(EntityIntelligent entity, Set<Behavior> running) {
        if (running == null || running.isEmpty()) return;
        var snapshot = tickSnapshot;
        int captured = 0;
        for (var behavior : running) {
            snapshot[captured++] = behavior;
        }
        try {
            for (int index = 0; index < captured; index++) {
                var behavior = snapshot[index];
                // Skip members removed by an earlier lifecycle callback in this same pass.
                if (!running.contains(behavior)) {
                    continue;
                }
                boolean shouldContinue;
                try {
                    shouldContinue = behavior.execute(entity);
                } catch (RuntimeException | Error failure) {
                    terminateBehavior(entity, behavior, true, failure);
                    throw failure;
                }
                if (!shouldContinue) {
                    terminateBehavior(entity, behavior, false, null);
                }
            }
        } finally {
            // Clear only the slots written above so the buffer cannot retain behavior references between ticks.
            Arrays.fill(snapshot, 0, captured, null);
        }
    }

    /**
     * Runs the selected terminal callback, marks the behavior stopped, and
     * removes it from both scheduler sets. On execution or start failure, the
     * triggering exception remains primary and callback or state-transition
     * failures are attached as suppressed exceptions. On normal completion or
     * preemption, the first lifecycle failure propagates only after stop-state
     * publication and set removal have been attempted. This ordering keeps
     * callback errors visible without allowing failed cleanup to strand a
     * control owner.
     */
    private void terminateBehavior(
            EntityIntelligent entity,
            Behavior behavior,
            boolean interrupted,
            Throwable primaryFailure
    ) {
        Throwable failure = primaryFailure;
        try {
            if (interrupted) {
                behavior.onInterrupt(entity);
            } else {
                behavior.onStop(entity);
            }
        } catch (RuntimeException | Error cleanupFailure) {
            if (failure == null) {
                failure = cleanupFailure;
            } else if (failure != cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
        }

        try {
            behavior.setBehaviorState(BehaviorState.STOP);
        } catch (RuntimeException | Error stateFailure) {
            if (failure == null) {
                failure = stateFailure;
            } else if (failure != stateFailure) {
                failure.addSuppressed(stateFailure);
            }
        } finally {
            runningCoreBehaviors.remove(behavior);
            runningBehaviors.remove(behavior);
        }

        if (primaryFailure == null && failure != null) {
            if (failure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (failure instanceof Error errorFailure) {
                throw errorFailure;
            }
            throw new AssertionError("Unexpected checked lifecycle failure", failure);
        }
    }

    /**
     * Sets whether a route refresh is pending. A true request discards the
     * current path and movement segment before the next search; clearing the
     * flag also cancels a refresh that has not yet been submitted. Submitted
     * asynchronous work is rejected only when a later route phase invalidates
     * its generation.
     */
    @Override
    public void setRouteUpdateRequired(boolean routeUpdateRequired) {
        this.routeUpdateRequired = routeUpdateRequired;
        this.routeResetRequested = routeUpdateRequired;
    }

    /**
     * Refreshes route searches and prepares movement segments for the
     * controllers. An absent route finder leaves directions untouched; an
     * absent move target invalidates cached nodes and clears directions. A new
     * target reference or changed coordinate snapshot also discards old nodes
     * before controllers can consume them. Valid route nodes are retained
     * until a target change, an explicit refresh, or route exhaustion.
     *
     * <p>
     * A pending refresh invalidates the old segment and submits work only when
     * {@code routeFinding} is clear. Exhausted usable paths search immediately,
     * while empty results increase a bounded retry delay. A successful route
     * resets that delay. Workers publish only when their captured target
     * identity, coordinates, and generation still match current memory. If
     * submission throws before the task starts, {@code routeFinding} remains
     * set because the task's cleanup never runs.
     *
     * <p>
     * Before controllers run, proximity to the current endpoint requests the
     * next node. An exhausted route clears directions only when advancement was
     * requested; each consumed node otherwise becomes the next segment
     * endpoint.
     */
    protected void updateRoute(EntityIntelligent entity) {
        if (routeFinder == null) return;

        Vector3dc moveTarget = memoryStorage.get(MemoryTypes.MOVE_TARGET);
        if (moveTarget == null) {
            if (routeTargetReference != null || routeTargetSnapshot != null) {
                invalidateRoute(entity);
                routeTargetReference = null;
                routeTargetSnapshot = null;
            }
            routeUpdateRequired = false;
            routeResetRequested = false;
            routeRetryTick = 0;
            entity.setMoveDirectionStart(null);
            entity.setMoveDirectionEnd(null);
            return;
        }

        if (routeTargetReference != moveTarget
                || routeTargetSnapshot == null
                || routeTargetSnapshot.distanceSquared(moveTarget) > 0.0001) {
            // Replace cached segments before a new search so an interrupted behavior cannot follow its old route.
            invalidateRoute(entity);
            routeTargetReference = moveTarget;
            routeTargetSnapshot = new Vector3d(moveTarget);
            routeRetryTick = ROUTE_RETRY_CYCLE;
            routeUpdateRequired = true;
            routeResetRequested = false;
        } else if (routeResetRequested) {
            invalidateRoute(entity);
            routeResetRequested = false;
        }

        if (!routeFinding) {
            boolean retryAllowed = false;
            routeRetryTick++;
            int retryCycle = getRouteRetryCycle(entity.isActive());
            if (routeRetryTick >= retryCycle) {
                routeRetryTick = 0;
                retryAllowed = true;
            }

            // Exhausted usable paths continue immediately; only repeated empty results wait for retry backoff,
            // preventing searches against unreachable destinations every tick.
            boolean routeExhausted = !hasNextNode()
                    && (!entity.hasMoveDirection() || entity.shouldUpdateMoveDirection());
            if ((routeUpdateRequired || routeExhausted)
                    && (routeUpdateRequired || routeRetryFailures == 0 || retryAllowed)) {
                routeUpdateRequired = false;
                routeFinding = true;
                var searchTarget = new Vector3d(moveTarget);
                routeSearchTarget = searchTarget;
                long searchGeneration = routeSearchGeneration;
                Vector3dc targetReference = moveTarget;

                // Capture identity, coordinates, and generation together so completion can reject any replacement.
                Server.getInstance().getVirtualThreadPool().submit(() -> {
                    try {
                        var result = routeFinder.search(entity, searchTarget);
                        if (!isCurrentRouteSearch(searchGeneration, targetReference, searchTarget)) {
                            return;
                        }

                        this.route = result;
                        this.nodeIndex = 0;
                        // Back off empty searches; usable routes reset failures so transient obstruction does not delay fresh navigation.
                        if (result.isEmpty()) {
                            routeRetryTick = 0;
                            routeRetryFailures = Math.min(
                                    routeRetryFailures + 1,
                                    ROUTE_RETRY_BACKOFF_MAX_LEVEL
                            );
                        } else {
                            routeRetryFailures = 0;
                        }
                    } finally {
                        // Release the single-search slot even when search fails or its result becomes stale.
                        routeFinding = false;
                    }
                });
            }
        }

        // Advance before controllers read the segment, allowing WalkController to
        // steer toward the next node in the same tick when this endpoint is reached.
        if (!entity.shouldUpdateMoveDirection() && entity.hasMoveDirection()) {
            var end = entity.getMoveDirectionEnd();
            if (end != null) {
                var loc = entity.getLocation();
                double dx = end.x() - loc.x();
                double dy = end.y() - loc.y();
                double dz = end.z() - loc.z();
                double distSq = dx * dx + dy * dy + dz * dz;
                // Entity width scales the horizontal arrival tolerance for waypoint advancement;
                // spatial routes add vertical separation so 3D waypoints can advance independently.
                var aabb = entity.getAABB();
                double bbWidth = aabb.maxX() - aabb.minX();
                double maxDist = bbWidth > 0.75 ? bbWidth / 2.0 : 0.75 - bbWidth / 2.0;
                if (distSq < maxDist * maxDist) {
                    entity.setShouldUpdateMoveDirection(true);
                }
            }
        }

        if (entity.shouldUpdateMoveDirection() || !entity.hasMoveDirection()) {
            if (hasNextNode()) {
                updateMoveDirection(entity);
                entity.setShouldUpdateMoveDirection(false);
            } else if (entity.shouldUpdateMoveDirection()) {
                entity.setMoveDirectionStart(null);
                entity.setMoveDirectionEnd(null);
                entity.setShouldUpdateMoveDirection(false);
            }
        }
    }

    /**
     * Invalidates cached route nodes and current movement segments before a
     * changed target or explicit refresh is routed.
     * The generation and published-search snapshot are updated before route state is cleared, so a worker completing
     * afterward cannot publish a result for the prior intent. This method does not cancel the underlying task; its
     * completion guard rejects stale work, and {@code updateRoute} starts the replacement after the old search releases
     * the single-search slot. Target-change callers must also update the reference and snapshot they intend to retain;
     * explicit-refresh callers retain the current target decision.
     */
    protected void invalidateRoute(EntityIntelligent entity) {
        // Advance before clearing nodes so worker completion cannot publish after this invalidation.
        routeSearchGeneration++;
        routeSearchTarget = null;
        route = List.of();
        nodeIndex = 0;
        routeRetryFailures = 0;
        entity.setMoveDirectionStart(null);
        entity.setMoveDirectionEnd(null);
        entity.setShouldUpdateMoveDirection(false);
    }

    /**
     * Returns the next empty-route retry interval for the entity's activity
     * state and the current consecutive-failure level. The first empty result
     * retries after the existing twenty active ticks; later empty results
     * double that delay up to four cycles, while inactive entities retain their
     * existing activity multiplier. A usable route or changed target resets
     * the failure level, so failed destinations back off without delaying a
     * newly selected route.
     */
    protected int getRouteRetryCycle(boolean active) {
        int activityMultiplier = active ? 1 : INACTIVE_ROUTE_MULTIPLIER;
        int failureMultiplier = 1 << routeRetryFailures;
        return ROUTE_RETRY_CYCLE * activityMultiplier * failureMultiplier;
    }

    /**
     * Returns whether an asynchronous result still belongs to the currently selected route decision.
     * The worker captures a target reference and a separate coordinate copy before search begins. Reference comparison
     * distinguishes equal-coordinate destinations selected by different behavior activations, while the coordinate
     * comparison detects mutation of a retained vector during search. The generation and {@code routeSearchTarget}
     * identity checks reject work invalidated by clearing or replacing the route; a {@code false} result leaves the
     * currently published route unchanged and must be checked immediately before publication.
     */
    protected boolean isCurrentRouteSearch(long generation, Vector3dc targetReference, Vector3dc searchTarget) {
        if (generation != routeSearchGeneration || routeSearchTarget != searchTarget) {
            return false;
        }
        var currentTarget = memoryStorage.get(MemoryTypes.MOVE_TARGET);
        return currentTarget == targetReference
                && currentTarget != null
                && currentTarget.distanceSquared(searchTarget) <= 0.0001;
    }

    /**
     * Returns whether the cached route contains another unconsumed waypoint
     * node.
     */
    protected boolean hasNextNode() {
        return route != null && nodeIndex < route.size();
    }

    /**
     * Returns the next route node and advances the index. An absent or
     * exhausted route returns {@code null} without advancing; callers must
     * coordinate consumption with asynchronous route replacement.
     */
    protected Node nextNode() {
        if (!hasNextNode()) return null;
        return route.get(nodeIndex++);
    }

    /**
     * Consumes a route node and sets the next movement segment. The previous
     * endpoint becomes its origin, or the entity's current position supplies
     * the origin when no endpoint exists.
     */
    protected void updateMoveDirection(EntityIntelligent entity) {
        var end = entity.getMoveDirectionEnd();
        var next = nextNode();
        if (next != null) {
            entity.setMoveDirectionStart(end != null ? end : new Vector3d(entity.getLocation().x(), entity.getLocation().y(), entity.getLocation().z()));
            entity.setMoveDirectionEnd(next.getVector());
        }
    }

    /**
     * Invokes every configured controller using the current entity and
     * memories.
     */
    protected void applyController(EntityIntelligent entity) {
        for (var controller : controllers) {
            controller.control(entity);
        }
    }
}
