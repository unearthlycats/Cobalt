package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityIntelligent;

/**
 * {@code EndermanAngerMetadataExecutor} mirrors Enderman target presence to Bedrock entity metadata. The attack-target
 * memory is the authoritative server-side anger signal, so target acquisition and loss drive one consistent visual
 * state instead of maintaining a second gameplay flag.
 *
 * <p>
 * AI behavior can run on a parallel tick while packet-visible entity state must be published through the behavior
 * group's sequential action queue. This executor observes only changes in whether a target exists and queues
 * {@code broadcastState} for those transitions; changing from one target to another does not produce redundant
 * metadata updates.
 *
 * <p>
 * The executor is registered as an always-eligible core behavior for Endermen. It owns no movement or look controls,
 * continues for the entity's lifetime, and leaves pursuit, target validation, and anger duration to the gaze sensor
 * and ordinary combat behavior.
 */
public class EndermanAngerMetadataExecutor implements BehaviorExecutor {

    /**
     * Anger state observed during the preceding execution.
     */
    private boolean previousAngry;

    /**
     * Resets the observation before the first tick so an already-acquired target can be published on execution.
     * The group may start core behaviors after sensors have run, so the first comparison must not assume calm metadata
     * was already sent for the current target.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        previousAngry = false;
    }

    /**
     * Compares attack-target presence with the last observed anger state and queues metadata publication only when
     * that boolean changes. The behavior group may execute AI on a parallel tick, so this method must not call
     * {@code broadcastState} directly from the executor. A target identity change does not affect the Bedrock angry
     * flag, and therefore does not require another packet; acquisition or loss does. The core behavior remains active
     * until its owning entity's behavior group is removed.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        boolean angry = entity.getMemoryStorage().get(MemoryTypes.ATTACK_TARGET) != null;
        if (angry != previousAngry) {
            previousAngry = angry;
            entity.getBehaviorGroup().addSyncedAction(entity::broadcastState);
        }
        return true;
    }

    /**
     * Clears retained observation state when the core behavior stops so a later activation republishes current anger.
     * Normal stopping follows a false executor result, and this always-running core behavior should stop only when its
     * owner removes or replaces the group.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        previousAngry = false;
    }

    /**
     * Clears retained observation state after interruption before the behavior group releases this core behavior.
     * The group invokes this callback for failed execution or cleanup, allowing a later activation to publish current
     * target presence instead of inheriting stale observation state.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        previousAngry = false;
    }
}
