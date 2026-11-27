package org.allaymc.api.entity.ai.behavior;

import org.allaymc.api.entity.interfaces.EntityIntelligent;

/**
 * {@code BehaviorExecutor} supplies active behavior work and lifecycle
 * callbacks for intelligent entities. The behavior group starts a behavior
 * before its first execution, keeps it running while execution returns {@code
 * true}, and distinguishes normal stopping from interruption or failure.
 *
 * <p>
 * A failed start or execution receives {@code onInterrupt} as cleanup before
 * the behavior is marked stopped and removed. Lifecycle callbacks may throw;
 * the group still releases scheduler ownership, preserves the first failure,
 * and attaches later cleanup failures as suppressed exceptions. Callbacks
 * should therefore release executor-owned state even when earlier work failed.
 * A normal {@code false} execution result instead invokes {@code onStop};
 * callback failure never leaves the behavior in the running set.
 *
 * @author daoge_cmd
 */
public interface BehaviorExecutor {

    /**
     * Runs one active tick and returns whether execution should continue. The
     * group invokes {@code onStop} when this returns {@code false}, while a
     * thrown runtime exception or error triggers {@code onInterrupt} cleanup
     * before the failure propagates.
     */
    boolean execute(EntityIntelligent entity);

    /**
     * Handles interruption before the group marks this behavior stopped.
     * Ordinary behaviors receive this callback when a higher-priority behavior
     * replaces them and when start or execution fails; cleanup failures
     * propagate after scheduler ownership is released.
     */
    default void onInterrupt(EntityIntelligent entity) {
    }

    /**
     * Handles activation before the group marks this behavior active. The group
     * can execute the behavior later in the same tick; if setup throws, the
     * group invokes {@code onInterrupt} to clean partial setup before rethrowing.
     */
    default void onStart(EntityIntelligent entity) {
    }

    /**
     * Handles normal completion after execution returns {@code false}. The
     * group marks the behavior stopped and removes it even when this callback
     * throws; its exception propagates after ownership release.
     */
    default void onStop(EntityIntelligent entity) {
    }
}
