package org.allaymc.server.entity.ai.behaviorgroup;

import org.allaymc.api.entity.ai.behavior.Behavior;
import org.allaymc.api.entity.ai.behavior.BehaviorControl;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.behavior.BehaviorState;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.ai.route.Node;
import org.allaymc.api.entity.ai.route.RouteFinder;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.joml.Vector3d;
import org.joml.primitives.AABBd;
import org.junit.jupiter.api.Test;
import org.allaymc.server.entity.ai.behavior.BehaviorImpl;
import org.allaymc.server.entity.ai.behavior.WeightedMultiBehavior;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@code BehaviorGroupImplTest} protects route-result publication from destinations superseded during asynchronous search.
 */
class BehaviorGroupImplTest {

    /**
     * Accepts the result for its original target, then rejects a new equal-coordinate target selected by another behavior.
     * Target identity and route generation must distinguish decisions even when their geometric endpoints match.
     */
    @Test
    void routeSearchRejectsReplacedEqualCoordinateTarget() {
        var group = BehaviorGroupImpl.builder().build();
        var originalTarget = new Vector3d(3, 64, 5);
        var searchTarget = new Vector3d(originalTarget);
        group.getMemoryStorage().put(MemoryTypes.MOVE_TARGET, originalTarget);
        group.routeSearchTarget = searchTarget;
        group.routeSearchGeneration = 4;

        assertTrue(group.isCurrentRouteSearch(4, originalTarget, searchTarget));

        var replacementTarget = new Vector3d(3, 64, 5);
        group.getMemoryStorage().put(MemoryTypes.MOVE_TARGET, replacementTarget);
        assertFalse(group.isCurrentRouteSearch(4, originalTarget, searchTarget));
    }

    /**
     * Rejects a search after its retained target vector changes coordinates while the worker is running.
     * The captured coordinate copy prevents a mutable memory value from making an obsolete route appear current.
     */
    @Test
    void routeSearchRejectsMutatedTargetCoordinates() {
        var group = BehaviorGroupImpl.builder().build();
        var target = new Vector3d(3, 64, 5);
        var searchTarget = new Vector3d(target);
        group.getMemoryStorage().put(MemoryTypes.MOVE_TARGET, target);
        group.routeSearchTarget = searchTarget;
        group.routeSearchGeneration = 2;

        target.x = 8;

        assertFalse(group.isCurrentRouteSearch(2, target, searchTarget));
    }

    /**
     * Confirms repeated empty searches back off for active entities and retain
     * the longer inactive-entity multiplier until the target is replaced.
     */
    @Test
    void emptyRouteRetriesBackOffWithinBound() {
        var group = BehaviorGroupImpl.builder().build();

        assertEquals(20, group.getRouteRetryCycle(true));
        group.routeRetryFailures = 1;
        assertEquals(40, group.getRouteRetryCycle(true));
        group.routeRetryFailures = 2;
        assertEquals(80, group.getRouteRetryCycle(true));
        assertEquals(320, group.getRouteRetryCycle(false));
    }

    /**
     * Keeps a valid active path while an asynchronous search remains available.
     * This prevents a fixed refresh timer from replacing usable waypoints and restarting an otherwise continuous movement segment.
     */
    @Test
    void validRouteDoesNotRequestPeriodicReplacement() {
        var target = new Vector3d(20, 64, 20);
        var routeFinder = mock(RouteFinder.class);
        var group = BehaviorGroupImpl.builder().routeFinder(routeFinder).build();
        group.getMemoryStorage().put(MemoryTypes.MOVE_TARGET, target);
        group.routeTargetReference = target;
        group.routeTargetSnapshot = new Vector3d(target);
        group.route = List.of(new Node(10, 64, 10));
        group.nodeIndex = 0;
        group.routeFinding = true;

        var entity = mock(EntityIntelligent.class);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.shouldUpdateMoveDirection()).thenReturn(false);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(10, 64, 10));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getAABB()).thenReturn(new AABBd(0, 0, 0, 0.6, 1.8, 0.6));

        for (int tick = 0; tick < 40; tick++) {
            group.updateRoute(entity);
        }

        assertFalse(group.isRouteUpdateRequired());
        assertEquals(0, group.nodeIndex);
    }

    /**
     * Clears an existing segment when a caller explicitly requests route recovery.
     * The pending search remains queued while an older asynchronous finder still owns the single-search slot.
     */
    @Test
    void explicitRouteRefreshInvalidatesCurrentSegment() {
        var target = new Vector3d(20, 64, 20);
        var group = BehaviorGroupImpl.builder()
                .routeFinder(mock(RouteFinder.class))
                .build();
        group.getMemoryStorage().put(MemoryTypes.MOVE_TARGET, target);
        group.routeTargetReference = target;
        group.routeTargetSnapshot = new Vector3d(target);
        group.routeSearchGeneration = 3;
        group.route = List.of(new Node(10, 64, 10));
        group.nodeIndex = 0;
        group.routeFinding = true;

        var entity = mock(EntityIntelligent.class);
        when(entity.hasMoveDirection()).thenReturn(true);
        when(entity.shouldUpdateMoveDirection()).thenReturn(false);
        when(entity.getMoveDirectionEnd()).thenReturn(new Vector3d(10, 64, 10));
        when(entity.getLocation()).thenReturn(new Location3d(0.5, 64, 0.5, null));
        when(entity.getAABB()).thenReturn(new AABBd(0, 0, 0, 0.6, 1.8, 0.6));

        group.setRouteUpdateRequired(true);
        group.updateRoute(entity);

        assertTrue(group.isRouteUpdateRequired());
        assertTrue(group.route.isEmpty());
        assertEquals(0, group.nodeIndex);
        assertEquals(4, group.routeSearchGeneration);
    }

    /**
     * Runs a lower-priority movement behavior beside a higher-priority look behavior.
     * Independent control claims must coexist so locomotion does not suppress head attention.
     */
    @Test
    void nonconflictingBehaviorsRunTogether() {
        var look = behavior(2, BehaviorControl.LOOK);
        var move = behavior(1, BehaviorControl.MOVE);
        var group = BehaviorGroupImpl.builder()
                .behavior(look)
                .behavior(move)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();

        assertEquals(BehaviorState.ACTIVE, look.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, move.getBehaviorState());
    }

    /**
     * Claims remain visible to controllers while their owners are active. Completing each executor removes its claim
     * before the next controller query.
     */
    @Test
    void activeControlClaimsTrackCoreAndOrdinaryBehaviorLifecycles() {
        var keepRunning = new AtomicBoolean(true);
        var core = BehaviorImpl.builder()
                .executor(entity -> keepRunning.get())
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.LOOK)
                .build();
        var ordinary = BehaviorImpl.builder()
                .executor(entity -> keepRunning.get())
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.JUMP)
                .build();
        var group = BehaviorGroupImpl.builder()
                .coreBehavior(core)
                .behavior(ordinary)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        assertFalse(group.hasActiveControlClaim(BehaviorControl.JUMP));
        group.tick();
        assertTrue(group.hasActiveControlClaim(BehaviorControl.LOOK));
        assertTrue(group.hasActiveControlClaim(BehaviorControl.JUMP));

        keepRunning.set(false);
        group.tick();
        assertFalse(group.hasActiveControlClaim(BehaviorControl.LOOK));
        assertFalse(group.hasActiveControlClaim(BehaviorControl.JUMP));
    }

    /**
     * Replaces a lower-priority owner when a higher-priority candidate claims the same movement control.
     * Interruption cleanup must run exactly once before the replacement enters the scheduler set.
     */
    @Test
    void higherPriorityBehaviorInterruptsConflictingOwner() {
        var interruptions = new AtomicInteger();
        var highPriorityEligible = new AtomicBoolean();
        var lowPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onInterrupt(EntityIntelligent entity) {
                        interruptions.incrementAndGet();
                    }
                })
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.MOVE)
                .build();
        var highPriority = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> highPriorityEligible.get())
                .priority(3)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(lowPriority)
                .behavior(highPriority)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();
        highPriorityEligible.set(true);
        group.tick();

        assertEquals(1, interruptions.get());
        assertEquals(BehaviorState.STOP, lowPriority.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, highPriority.getBehaviorState());
    }

    /**
     * Resolves conflicting claims consistently across core and ordinary behavior sets.
     * A higher-priority ordinary behavior must interrupt a core owner of the same control.
     */
    @Test
    void ordinaryBehaviorCanInterruptConflictingCoreBehavior() {
        var core = behavior(0, BehaviorControl.LOOK);
        var ordinary = behavior(2, BehaviorControl.LOOK);
        var group = BehaviorGroupImpl.builder()
                .coreBehavior(core)
                .behavior(ordinary)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();

        assertEquals(BehaviorState.STOP, core.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, ordinary.getBehaviorState());
    }

    /**
     * Preserves the first configured active behavior when equal-priority candidates claim the same control.
     * Stable configuration order determines which executor writes the shared intent.
     */
    @Test
    void equalPriorityConflictKeepsFirstConfiguredBehavior() {
        var first = behavior(2, BehaviorControl.TARGET);
        var second = behavior(2, BehaviorControl.TARGET);
        var group = BehaviorGroupImpl.builder()
                .behavior(first)
                .behavior(second)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();

        assertEquals(BehaviorState.ACTIVE, first.getBehaviorState());
        assertEquals(BehaviorState.STOP, second.getBehaviorState());
    }

    /**
     * Starts higher-priority candidates before lower-priority candidates even when registration order is reversed.
     * This protects deterministic arbitration from source-set iteration order.
     */
    @Test
    void higherPriorityCandidateStartsBeforeEarlierRegisteredLowerPriorityBehavior() {
        var startOrder = new ArrayList<String>();
        var lowPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onStart(EntityIntelligent entity) {
                        startOrder.add("low");
                    }
                })
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.MOVE)
                .build();
        var highPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onStart(EntityIntelligent entity) {
                        startOrder.add("high");
                    }
                })
                .evaluator(entity -> true)
                .priority(3)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(lowPriority)
                .behavior(highPriority)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();

        assertEquals(List.of("high"), startOrder);
        assertEquals(BehaviorState.STOP, lowPriority.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, highPriority.getBehaviorState());
    }

    /**
     * Allows a declared empty-control behavior to run beside a higher-priority movement owner.
     * Explicit independence must not be mistaken for an omitted legacy declaration.
     */
    @Test
    void explicitlyEmptyControlsDoNotUseLegacyPriorityConflicts() {
        var movement = behavior(4, BehaviorControl.MOVE);
        var independentChild = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> true)
                .controls()
                .build();
        var independent = WeightedMultiBehavior.builder()
                .behavior(independentChild)
                .priority(1)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(movement)
                .behavior(independent)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();

        assertTrue(independent.usesControlArbitration());
        assertEquals(BehaviorState.ACTIVE, movement.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, independent.getBehaviorState());
    }

    /**
     * Uses the selected child's movement claim when arbitrating a weighted composite.
     * A higher-priority movement behavior must interrupt the composite instead of treating its wrapper as claim-free.
     */
    @Test
    void weightedCompositeDelegatesSelectedChildControls() {
        var replacementEligible = new AtomicBoolean();
        var child = behavior(1, BehaviorControl.MOVE);
        var composite = WeightedMultiBehavior.builder()
                .behavior(child)
                .priority(2)
                .build();
        var replacement = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> replacementEligible.get())
                .priority(4)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(composite)
                .behavior(replacement)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();
        assertTrue(composite.usesControlArbitration());
        assertEquals(java.util.Set.of(BehaviorControl.MOVE), composite.getControls());

        replacementEligible.set(true);
        group.tick();

        assertEquals(BehaviorState.STOP, composite.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, replacement.getBehaviorState());
    }

    /**
     * Releases a movement owner when its executor fails and cleanup also throws.
     * The execution error remains primary, cleanup is suppressed, and a waiting owner can start next tick.
     */
    @Test
    void executionFailureReleasesControlsAndPreservesCleanupFailure() {
        var highPriorityEligible = new AtomicBoolean(true);
        var executionFailure = new IllegalStateException("execution failed");
        var cleanupFailure = new IllegalArgumentException("cleanup failed");
        var lowPriority = behavior(1, BehaviorControl.MOVE);
        var highPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        throw executionFailure;
                    }

                    @Override
                    public void onInterrupt(EntityIntelligent entity) {
                        throw cleanupFailure;
                    }
                })
                .evaluator(entity -> highPriorityEligible.get())
                .priority(3)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(lowPriority)
                .behavior(highPriority)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        var thrown = assertThrows(IllegalStateException.class, group::tick);
        assertSame(executionFailure, thrown);
        assertEquals(1, thrown.getSuppressed().length);
        assertSame(cleanupFailure, thrown.getSuppressed()[0]);
        assertEquals(BehaviorState.STOP, highPriority.getBehaviorState());

        highPriorityEligible.set(false);
        group.tick();

        assertEquals(BehaviorState.ACTIVE, lowPriority.getBehaviorState());
    }

    /**
     * Releases controls when normal-stop cleanup fails after execution returns false.
     * The failed owner is stopped before the exception propagates, allowing another candidate to proceed.
     */
    @Test
    void stopFailureReleasesControls() {
        var highPriorityEligible = new AtomicBoolean(true);
        var lowPriority = behavior(1, BehaviorControl.MOVE);
        var highPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return false;
                    }

                    @Override
                    public void onStop(EntityIntelligent entity) {
                        throw new IllegalStateException("stop failed");
                    }
                })
                .evaluator(entity -> highPriorityEligible.get())
                .priority(3)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(lowPriority)
                .behavior(highPriority)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        assertThrows(IllegalStateException.class, group::tick);
        assertEquals(BehaviorState.STOP, highPriority.getBehaviorState());

        highPriorityEligible.set(false);
        group.tick();

        assertEquals(BehaviorState.ACTIVE, lowPriority.getBehaviorState());
    }

    /**
     * Stops an interrupted owner even when its interruption callback fails.
     * The replacement waits until the next tick, avoiding both permanent claims and masked cleanup errors.
     */
    @Test
    void interruptionFailureReleasesControlsBeforePropagating() {
        var highPriorityEligible = new AtomicBoolean();
        var lowPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onInterrupt(EntityIntelligent entity) {
                        throw new IllegalStateException("interrupt failed");
                    }
                })
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.MOVE)
                .build();
        var highPriority = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> highPriorityEligible.get())
                .priority(3)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(lowPriority)
                .behavior(highPriority)
                .build();
        group.setEntity(mock(EntityIntelligent.class));
        group.tick();
        highPriorityEligible.set(true);

        assertThrows(IllegalStateException.class, group::tick);
        assertEquals(BehaviorState.STOP, lowPriority.getBehaviorState());
        assertEquals(BehaviorState.STOP, highPriority.getBehaviorState());

        group.tick();

        assertEquals(BehaviorState.ACTIVE, highPriority.getBehaviorState());
    }

    /**
     * Cleans partial executor setup when a candidate's start callback throws.
     * The failed candidate is stopped and never enters the running set.
     */
    @Test
    void startFailureRunsInterruptionCleanupAndLeavesCandidateStopped() {
        var candidateEligible = new AtomicBoolean(true);
        var interruptions = new AtomicInteger();
        var candidate = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onStart(EntityIntelligent entity) {
                        throw new IllegalStateException("start failed");
                    }

                    @Override
                    public void onInterrupt(EntityIntelligent entity) {
                        interruptions.incrementAndGet();
                    }
                })
                .evaluator(entity -> candidateEligible.get())
                .priority(2)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder().behavior(candidate).build();
        group.setEntity(mock(EntityIntelligent.class));

        assertThrows(IllegalStateException.class, group::tick);

        assertEquals(1, interruptions.get());
        assertEquals(BehaviorState.STOP, candidate.getBehaviorState());

        candidateEligible.set(false);
        group.tick();

        assertEquals(BehaviorState.STOP, candidate.getBehaviorState());
    }

    /**
     * Preserves all current owners when one of several conflicts blocks a candidate.
     * The scheduler must inspect every conflict before interrupting any lower-priority behavior.
     */
    @Test
    void blockedCandidateDoesNotInterruptEarlierLowerPriorityConflict() {
        var lowInterruptions = new AtomicInteger();
        var blockingOwnerEligible = new AtomicBoolean();
        var highPriorityEligible = new AtomicBoolean();
        var lowPriority = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onInterrupt(EntityIntelligent entity) {
                        lowInterruptions.incrementAndGet();
                    }
                })
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.MOVE)
                .build();
        var blockingOwner = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> blockingOwnerEligible.get())
                .priority(5)
                .controls(BehaviorControl.LOOK)
                .build();
        var candidate = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> highPriorityEligible.get())
                .priority(4)
                .controls(BehaviorControl.MOVE, BehaviorControl.LOOK)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(lowPriority)
                .behavior(blockingOwner)
                .behavior(candidate)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();
        blockingOwnerEligible.set(true);
        highPriorityEligible.set(true);
        group.tick();

        assertEquals(0, lowInterruptions.get());
        assertEquals(BehaviorState.ACTIVE, lowPriority.getBehaviorState());
        assertEquals(BehaviorState.ACTIVE, blockingOwner.getBehaviorState());
        assertEquals(BehaviorState.STOP, candidate.getBehaviorState());
    }

    /**
     * Keeps a bound group's active behavior when the same entity is rebound and rejects a different owner.
     * This prevents setEntity from silently resetting scheduler ownership without lifecycle cleanup.
     */
    @Test
    void entityBindingIsIdempotentAndRejectsCrossEntityReuse() {
        var starts = new AtomicInteger();
        var active = BehaviorImpl.builder()
                .executor(new BehaviorExecutor() {
                    @Override
                    public boolean execute(EntityIntelligent entity) {
                        return true;
                    }

                    @Override
                    public void onStart(EntityIntelligent entity) {
                        starts.incrementAndGet();
                    }
                })
                .evaluator(entity -> true)
                .priority(1)
                .controls(BehaviorControl.MOVE)
                .build();
        var group = BehaviorGroupImpl.builder().behavior(active).build();
        var entity = mock(EntityIntelligent.class);
        group.setEntity(entity);
        group.tick();

        group.setEntity(entity);
        group.tick();

        assertEquals(1, starts.get());
        assertThrows(IllegalStateException.class, () -> group.setEntity(mock(EntityIntelligent.class)));
        assertEquals(BehaviorState.ACTIVE, active.getBehaviorState());
    }

    /**
     * Keeps the prior global priority rule when both ordinary behaviors omit control declarations.
     * This protects existing plugin and built-in behavior groups while callers migrate to explicit resource ownership.
     */
    @Test
    void unclaimedOrdinaryBehaviorsRetainLegacyPriorityArbitration() {
        var lowPriorityEligible = new AtomicBoolean();
        var highPriority = behavior(3);
        var lowPriority = BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> lowPriorityEligible.get())
                .priority(1)
                .build();
        var group = BehaviorGroupImpl.builder()
                .behavior(highPriority)
                .behavior(lowPriority)
                .build();
        group.setEntity(mock(EntityIntelligent.class));

        group.tick();
        lowPriorityEligible.set(true);
        group.tick();

        assertEquals(BehaviorState.ACTIVE, highPriority.getBehaviorState());
        assertEquals(BehaviorState.STOP, lowPriority.getBehaviorState());
    }

    /**
     * Creates an always-eligible behavior for scheduler ownership tests.
     */
    private static Behavior behavior(int priority, BehaviorControl control) {
        return BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> true)
                .priority(priority)
                .controls(control)
                .build();
    }

    /**
     * Creates an always-eligible behavior without resource claims to test legacy scheduling.
     */
    private static Behavior behavior(int priority) {
        return BehaviorImpl.builder()
                .executor(entity -> true)
                .evaluator(entity -> true)
                .priority(priority)
                .build();
    }
}
