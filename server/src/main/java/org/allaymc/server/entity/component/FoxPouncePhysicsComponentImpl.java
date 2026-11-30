package org.allaymc.server.entity.component;

import org.allaymc.api.eventbus.EventHandler;
import org.allaymc.server.entity.component.event.CEntityBeforeTeleportEvent;

/**
 * {@code FoxPouncePhysicsComponentImpl} supplies Fox-specific landing handling to the ordinary collision and fall
 * pipeline. It prevents the Fox's own pounce descent from becoming fall damage while preserving normal fall
 * processing for later landings.
 *
 * <p>
 * The base physics component accumulates downward displacement after an upward interval, so a ballistic pounce can
 * exceed the ordinary fall-damage threshold even though the Fox initiated the jump itself. {@code beginPounce} arms a
 * one-landing marker only after the pounce velocity is accepted and clears any prior distance. At the next grounded
 * landing, this component clears the marker and accumulated distance before dispatching the inherited landing path
 * with zero fall distance; collision resolution, cancellable fall events, and supporting-block callbacks still run.
 *
 * <p>
 * The marker is consumed before inherited callbacks, so event cancellation or failure cannot leave protection armed
 * for a later ordinary fall. Teleport handling also clears the marker before the base component resets motion and fall
 * distance. No gravity, collision, or general fall-damage rule is changed.
 */
public final class FoxPouncePhysicsComponentImpl extends EntityPhysicsComponentImpl {

    /**
     * Whether the next grounded landing belongs to an accepted Fox pounce.
     */
    private boolean pounceFallProtection;

    /**
     * Arms protection for the next landing and clears distance accumulated before launch.
     * Call only after pounce velocity has been accepted; landing consumes this one-shot state before fall callbacks.
     */
    public void beginPounce() {
        pounceFallProtection = true;
        resetFallDistance();
    }

    /**
     * Clears pending pounce protection without changing ordinary physics state.
     * Call when launch recovery ends without a protected landing.
     */
    public void clearPounceFallProtection() {
        pounceFallProtection = false;
    }

    /**
     * Processes a landing while consuming pounce protection, or delegates an ordinary fall unchanged.
     * A protected landing still runs the inherited cancellable event and block callback path, but its fall distance is
     * zero. The marker and accumulator are cleared before delegation so a cancelled or failing callback cannot
     * protect a later unrelated fall.
     */
    @Override
    public void onFall(double fallDistance) {
        if (pounceFallProtection) {
            pounceFallProtection = false;
            resetFallDistance();
            super.onFall(0);
            return;
        }
        super.onFall(fallDistance);
    }

    /**
     * Clears one-shot pounce protection before the base teleport handler resets motion and fall distance.
     * The inherited handler still performs its ordinary cleanup, including the cancellable zero-motion request.
     */
    @EventHandler
    @Override
    protected void onBeforeTeleport(CEntityBeforeTeleportEvent event) {
        pounceFallProtection = false;
        super.onBeforeTeleport(event);
    }
}
