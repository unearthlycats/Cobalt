package org.allaymc.api.entity.ai.behavior;

/**
 * {@code BehaviorControl} identifies an exclusive AI resource that an active
 * behavior may own. The scheduler uses these claims to let unrelated work run
 * together while preventing competing behaviors from writing the same movement,
 * look, target, or jump intent during one entity tick.
 */
public enum BehaviorControl {

    /**
     * Movement route, direction, or locomotion intent.
     */
    MOVE,

    /**
     * Body, head, or look-target intent.
     */
    LOOK,

    /**
     * Combat or interaction target selection.
     */
    TARGET,

    /**
     * Jump or leap intent.
     */
    JUMP
}
