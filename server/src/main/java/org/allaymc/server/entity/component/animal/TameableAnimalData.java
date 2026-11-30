package org.allaymc.server.entity.component.animal;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.entity.type.EntityTypes;
import org.allaymc.api.pdc.PersistentDataType;
import org.allaymc.api.utils.DyeColor;
import org.allaymc.api.utils.identifier.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.joml.Vector3d;

import java.util.UUID;

/**
 * {@code TameableAnimalData} owns the persistent owner and sitting keys shared by generic Wolf and Cat registrations.
 * The entity type gates every read and write, keeping unrelated entities' persistent containers unaffected; the same
 * store also retains each tamed pet's dyeable collar color.
 *
 * <p>
 * Owner identity is stored as a UUID string rather than a runtime entity ID, because runtime IDs change when entities
 * or players are recreated. Sitting and collar dye are separate persistent values; malformed owner IDs are logged and
 * treated as absent, while invalid collar ordinals are removed and use the vanilla red default.
 */
public final class TameableAnimalData {

    /**
     * Persistent UUID key identifying the owning player.
     */
    private static final Identifier OWNER_UUID_KEY = new Identifier("allay", "tame_owner_uuid");
    /**
     * Persistent boolean key recording the owner's sit command.
     */
    private static final Identifier SITTING_KEY = new Identifier("allay", "tame_sitting");
    /**
     * Persistent integer key recording the dye ordinal shown on a tamed pet's collar.
     */
    private static final Identifier COLLAR_COLOR_KEY = new Identifier("allay", "tame_collar_color");
    /**
     * Logger for malformed persistent owner metadata.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(TameableAnimalData.class);

    /**
     * Prevents construction of the shared tameable state utility.
     */
    private TameableAnimalData() {
    }

    /**
     * Returns whether the entity is one of the Wolf or Cat types supported by this data contract.
     */
    public static boolean isTameable(Entity entity) {
        return entity != null
                && (entity.getEntityType() == EntityTypes.WOLF || entity.getEntityType() == EntityTypes.CAT);
    }

    /**
     * Returns the owner's persistent UUID or {@code null} when no valid owner is stored.
     */
    public static UUID getOwnerUuid(Entity entity) {
        if (!isTameable(entity)) {
            return null;
        }
        var storedUuid = entity.getPersistentDataContainer().get(OWNER_UUID_KEY, PersistentDataType.STRING);
        if (storedUuid == null) {
            return null;
        }
        try {
            return UUID.fromString(storedUuid);
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Ignoring malformed tame-owner UUID on entity type {}", entity.getEntityType().getIdentifier());
            entity.getPersistentDataContainer().remove(OWNER_UUID_KEY);
            return null;
        }
    }

    /**
     * Returns whether a supported Wolf or Cat has a valid persistent owner UUID.
     */
    public static boolean isTamed(Entity entity) {
        return getOwnerUuid(entity) != null;
    }

    /**
     * Stores the owner's persistent UUID and clears a previous sit command.
     */
    public static void setOwner(Entity entity, UUID ownerUuid) {
        if (!isTameable(entity)) {
            throw new IllegalArgumentException("Only Wolves and Cats can be assigned an owner");
        }
        entity.getPersistentDataContainer().set(OWNER_UUID_KEY, PersistentDataType.STRING, ownerUuid.toString());
        setSitting(entity, false);
    }

    /**
     * Returns the stored sitting state, defaulting to {@code false}.
     */
    public static boolean isSitting(Entity entity) {
        if (!isTameable(entity)) {
            return false;
        }
        Boolean sitting = entity.getPersistentDataContainer().getOrDefault(
                SITTING_KEY,
                PersistentDataType.BOOLEAN,
                false
        );
        return Boolean.TRUE.equals(sitting);
    }

    /**
     * Returns a tamed Wolf or Cat's collar dye, defaulting to red when no color was stored. Invalid ordinals are logged
     * and removed before red is returned, preventing malformed plugin metadata from breaking client metadata encoding.
     * A valid stored ordinal is converted through {@code DyeColor.from}; the result uses declaration order required
     * by the Bedrock collar color field rather than the reversed wool index. The getter never interprets an invalid
     * integer as a color, so corrupt saved state cannot silently select an unrelated collar appearance.
     *
     * @throws IllegalArgumentException if the entity is neither a Wolf nor a Cat
     */
    public static DyeColor getCollarColor(Entity entity) {
        if (!isTameable(entity)) {
            throw new IllegalArgumentException("Only Wolves and Cats have collars");
        }
        int ordinal = entity.getPersistentDataContainer().getOrDefault(
                COLLAR_COLOR_KEY,
                PersistentDataType.INTEGER,
                DyeColor.RED.ordinal()
        );
        if (ordinal < 0 || ordinal >= DyeColor.values().length) {
            LOGGER.warn("Ignoring malformed tame-collar color on entity type {}", entity.getEntityType().getIdentifier());
            entity.getPersistentDataContainer().remove(COLLAR_COLOR_KEY);
            return DyeColor.RED;
        }
        return DyeColor.from(ordinal);
    }

    /**
     * Stores a supported tameable entity's collar color for persistence and metadata encoding. The value is retained
     * as its declaration ordinal so protocol serialization and saved custom data use the same mapping.
     *
     * @throws IllegalArgumentException if the entity is neither a Wolf nor a Cat
     */
    public static void setCollarColor(Entity entity, DyeColor color) {
        if (!isTameable(entity)) {
            throw new IllegalArgumentException("Only Wolves and Cats have collars");
        }
        entity.getPersistentDataContainer().set(COLLAR_COLOR_KEY, PersistentDataType.INTEGER, color.ordinal());
    }

    /**
     * Stores the owner's requested sitting state and immediately clears
     * navigation, owner/attack memories, and horizontal motion for the same
     * entity. Standing restores normal scheduler eligibility but does not
     * replay a prior route; callers own whether a broadcast follows the state
     * change.
     *
     * @param entity Wolf or Cat receiving the sitting command
     * @param sitting whether the supported tameable entity should remain seated
     * @throws IllegalArgumentException if the entity is neither a Wolf nor a Cat
     */
    public static void setSitting(Entity entity, boolean sitting) {
        if (!isTameable(entity)) {
            throw new IllegalArgumentException("Only Wolves and Cats can be commanded to sit");
        }
        entity.getPersistentDataContainer().set(SITTING_KEY, PersistentDataType.BOOLEAN, sitting);
        if (entity instanceof EntityIntelligent animal) {
            animal.setMoveTarget(null);
            animal.setMoveDirectionStart(null);
            animal.setMoveDirectionEnd(null);
            animal.setShouldUpdateMoveDirection(false);
            animal.setMotion(new Vector3d());
            if (sitting) {
                animal.getMemoryStorage().put(org.allaymc.api.entity.ai.memory.MemoryTypes.OWNER_TARGET, null);
                animal.getMemoryStorage().put(org.allaymc.api.entity.ai.memory.MemoryTypes.ATTACK_TARGET, null);
            }
        }
    }

    /**
     * Returns the currently controlled owner entity in this entity's dimension, or {@code null} while the owner is
     * offline or in another dimension.
     */
    public static EntityPlayer findOwner(Entity entity) {
        var ownerUuid = getOwnerUuid(entity);
        if (ownerUuid == null || entity.getDimension() == null) {
            return null;
        }
        for (var player : entity.getDimension().getPlayers()) {
            var controlledEntity = player.getControlledEntity();
            if (controlledEntity != null && ownerUuid.equals(controlledEntity.getUniqueId())) {
                return controlledEntity;
            }
        }
        return null;
    }

    /**
     * Resolves the owner's current runtime ID for client metadata or returns the protocol no-owner sentinel.
     */
    public static long getOwnerRuntimeId(Entity entity) {
        var owner = findOwner(entity);
        return owner == null ? -1L : owner.getRuntimeId();
    }
}
