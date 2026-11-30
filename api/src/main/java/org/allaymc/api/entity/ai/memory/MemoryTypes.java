package org.allaymc.api.entity.ai.memory;

import org.allaymc.api.utils.identifier.Identifier;
import org.joml.Vector3dc;

/**
 * {@code MemoryTypes} defines the shared keys used by built-in AI producers and
 * consumers. The static keys coordinate observations and control inputs through
 * {@code MemoryStorage}; position keys carry world coordinates, entity
 * references use runtime IDs, and event timestamps use entity ticks. Each key's
 * supplier defines the value read before a producer stores an entry.
 *
 * @author daoge_cmd
 */
public final class MemoryTypes {

    /**
     * World position to face; default {@code null}.
     */
    public static final MemoryType<Vector3dc> LOOK_TARGET =
            new MemoryType<>(new Identifier("minecraft:look_target"));

    /**
     * World position to approach; default {@code null}.
     */
    public static final MemoryType<Vector3dc> MOVE_TARGET =
            new MemoryType<>(new Identifier("minecraft:move_target"));

    /**
     * Current movement segment origin; default {@code null}.
     */
    public static final MemoryType<Vector3dc> MOVE_DIRECTION_START =
            new MemoryType<>(new Identifier("minecraft:move_direction_start"));

    /**
     * Current movement segment destination; default {@code null}.
     */
    public static final MemoryType<Vector3dc> MOVE_DIRECTION_END =
            new MemoryType<>(new Identifier("minecraft:move_direction_end"));

    /**
     * Movement segment refresh request; default {@code false}.
     */
    public static final MemoryType<Boolean> SHOULD_UPDATE_MOVE_DIRECTION =
            new MemoryType<>(new Identifier("minecraft:should_update_move_direction"), () -> false);

    /**
     * Pitch rotation enable flag; default {@code true}.
     */
    public static final MemoryType<Boolean> ENABLE_PITCH =
            new MemoryType<>(new Identifier("minecraft:enable_pitch"), () -> true);

    /**
     * Controller movement speed value; default {@code 0.1f}.
     */
    public static final MemoryType<Float> MOVEMENT_SPEED =
            new MemoryType<>(new Identifier("minecraft:movement_speed"), () -> 0.1f);

    /**
     * Water surface lift enable flag; default {@code true}.
     */
    public static final MemoryType<Boolean> ENABLE_LIFT_FORCE =
            new MemoryType<>(new Identifier("minecraft:enable_lift_force"), () -> true);

    /**
     * Water descent force enable flag; default {@code true}.
     */
    public static final MemoryType<Boolean> ENABLE_DIVE_FORCE =
            new MemoryType<>(new Identifier("minecraft:enable_dive_force"), () -> true);

    /**
     * Entity tick of latest feeding; default {@code -1L}.
     */
    public static final MemoryType<Long> LAST_BE_FEED_TIME =
            new MemoryType<>(new Identifier("minecraft:last_be_feed_time"), () -> -1L);

    /**
     * Entity tick of latest love entry; default {@code -1L}.
     */
    public static final MemoryType<Long> LAST_IN_LOVE_TIME =
            new MemoryType<>(new Identifier("minecraft:last_in_love_time"), () -> -1L);

    /**
     * Current breeding eligibility flag; default {@code false}.
     */
    public static final MemoryType<Boolean> IS_IN_LOVE =
            new MemoryType<>(new Identifier("minecraft:is_in_love"), () -> false);

    /**
     * Entity spawn timestamp slot; default {@code 0L}.
     */
    public static final MemoryType<Long> ENTITY_SPAWN_TIME =
            new MemoryType<>(new Identifier("minecraft:entity_spawn_time"), () -> 0L);

    /**
     * Nearest feeding player runtime ID; default {@code null}.
     */
    public static final MemoryType<Long> NEAREST_FEEDING_PLAYER =
            new MemoryType<>(new Identifier("minecraft:nearest_feeding_player"));

    /**
     * Nearest sensed player runtime ID; default {@code null}.
     */
    public static final MemoryType<Long> NEAREST_PLAYER =
            new MemoryType<>(new Identifier("minecraft:nearest_player"));

    /**
     * Current retaliation target runtime ID; default {@code null}.
     */
    public static final MemoryType<Long> ATTACK_TARGET =
            new MemoryType<>(new Identifier("minecraft:attack_target"));

    /**
     * Creeper fuse progress in entity ticks; default {@code 0}.
     */
    public static final MemoryType<Integer> CREEPER_FUSE_TICKS =
            new MemoryType<>(new Identifier("minecraft:creeper_fuse_ticks"), () -> 0);

    /**
     * Creeper ignition state used by server-side metadata encoding; default {@code false}.
     */
    public static final MemoryType<Boolean> CREEPER_IGNITED =
            new MemoryType<>(new Identifier("minecraft:creeper_ignited"), () -> false);

    /**
     * Guardian laser charge progress in behavior ticks; default {@code 0}.
     */
    public static final MemoryType<Integer> GUARDIAN_ATTACK_TICKS =
            new MemoryType<>(new Identifier("minecraft:guardian_attack_ticks"), () -> 0);

    /**
     * Guardian laser cooldown progress in behavior ticks; default {@code 0}.
     */
    public static final MemoryType<Integer> GUARDIAN_ATTACK_COOLDOWN =
            new MemoryType<>(new Identifier("minecraft:guardian_attack_cooldown"), () -> 0);

    /**
     * Whether a Bat is currently resting beneath a solid ceiling.
     */
    public static final MemoryType<Boolean> BAT_RESTING =
            new MemoryType<>(new Identifier("minecraft:bat_resting"), () -> false);

    /**
     * Earliest entity tick when a Goat may select another ram target; default {@code 0L}.
     */
    public static final MemoryType<Long> GOAT_RAM_COOLDOWN_UNTIL =
            new MemoryType<>(new Identifier("minecraft:goat_ram_cooldown_until"), () -> 0L);

    /**
     * Whether a Goat is actively charging a ram attack; default {@code false}.
     */
    public static final MemoryType<Boolean> GOAT_RAM_ATTACKING =
            new MemoryType<>(new Identifier("minecraft:goat_ram_attacking"), () -> false);

    // Iron Golem attack memory preserves the visible windup and cooldown across behavior activations.
    /**
     * Whether an Iron Golem is raising its arms during an attack windup; default {@code false}.
     */
    public static final MemoryType<Boolean> IRON_GOLEM_ATTACKING =
            new MemoryType<>(new Identifier("minecraft:iron_golem_attacking"), () -> false);

    /**
     * Earliest entity tick when an Iron Golem may begin another attack; default {@code 0L}.
     */
    public static final MemoryType<Long> IRON_GOLEM_ATTACK_COOLDOWN_UNTIL =
            new MemoryType<>(new Identifier("minecraft:iron_golem_attack_cooldown_until"), () -> 0L);

    // Skeleton bow memory connects the server-side charge interval to Bedrock's held-item attack animation.
    /**
     * Whether a bow-using Skeleton is charging a shot; default {@code false}.
     */
    public static final MemoryType<Boolean> SKELETON_DRAWING_BOW =
            new MemoryType<>(new Identifier("minecraft:skeleton_drawing_bow"), () -> false);

    /**
     * Whether a Fox is stalking selected prey before a pounce; default {@code false}.
     */
    public static final MemoryType<Boolean> FOX_STALKING =
            new MemoryType<>(new Identifier("minecraft:fox_stalking"), () -> false);

    /**
     * Whether a Fox is interested in prey during its synchronized preparation or pounce; default {@code false}.
     */
    public static final MemoryType<Boolean> FOX_INTERESTED =
            new MemoryType<>(new Identifier("minecraft:fox_interested"), () -> false);

    /**
     * Runtime ID of the nearest edible dropped item selected when no prey is available; default {@code null}.
     */
    public static final MemoryType<Long> FOX_FOOD_TARGET =
            new MemoryType<>(new Identifier("minecraft:fox_food_target"));

    /**
     * Runtime ID of an online tameable-animal owner; default {@code null}.
     */
    public static final MemoryType<Long> OWNER_TARGET =
            new MemoryType<>(new Identifier("minecraft:owner_target"));

    /**
     * Runtime ID of the nearest entity causing a species-specific escape; default {@code null}.
     */
    public static final MemoryType<Long> FEAR_TARGET =
            new MemoryType<>(new Identifier("minecraft:fear_target"));

    /**
     * Runtime ID of the nearest visible Villager target for Zombie-family AI; default {@code null}.
     */
    public static final MemoryType<Long> NEAREST_VILLAGER =
            new MemoryType<>(new Identifier("minecraft:nearest_villager"));

    /**
     * Selected breeding spouse runtime ID; default {@code null}.
     */
    public static final MemoryType<Long> ENTITY_SPOUSE =
            new MemoryType<>(new Identifier("minecraft:entity_spouse"));

    /**
     * Most recent feeder runtime ID; default {@code null}.
     */
    public static final MemoryType<Long> LAST_FEED_PLAYER =
            new MemoryType<>(new Identifier("minecraft:last_feed_player"));

    /**
     * Entity tick of latest egg spawning; default {@code 0L}.
     */
    public static final MemoryType<Long> LAST_EGG_SPAWN_TIME =
            new MemoryType<>(new Identifier("minecraft:last_egg_spawn_time"), () -> 0L);

    /**
     * Prevents instantiation of the shared built-in AI memory key holder.
     */
    private MemoryTypes() {
    }
}
