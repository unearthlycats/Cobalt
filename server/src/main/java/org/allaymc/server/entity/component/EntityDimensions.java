package org.allaymc.server.entity.component;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.allaymc.api.utils.identifier.Identifier;
import org.joml.primitives.AABBd;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * {@code EntityDimensions} supplies entity-local collision bounds from the
 * checked-in vanilla entity definitions. {@code EntityBaseComponentImpl} uses
 * these bounds for physics and client dimensions, while variant-sensitive
 * entries select canonical adult bounds and newer identifiers reuse matching
 * vanilla definitions.
 *
 * <p>
 * The definitions store bounds at a reference world height of {@code 64}.
 * Loading subtracts that height from both vertical coordinates while retaining
 * horizontal offsets, producing boxes relative to each entity's feet and
 * center. The resource is parsed once into an unmodifiable identifier map;
 * stored {@link AABBd} instances remain private because the vector type is
 * mutable, and each lookup returns a copy. Types without usable source bounds
 * retain the base component's humanoid fallback rather than fabricated data.
 */
final class EntityDimensions {

    /**
     * World height at which the source definitions record entity bounds.
     */
    private static final double REFERENCE_WORLD_Y = 64.0;

    /**
     * Parsed bounds indexed by the full namespaced entity identifier.
     */
    private static final Map<String, AABBd> ENTITY_BOXES = loadEntityBoxes();
    /**
     * Adult defaults replace source boxes captured from known scaled variants
     * before the base component applies baby scale to the entity.
     */
    private static final Map<String, AABBd> ADULT_BOX_OVERRIDES = Map.of(
            "minecraft:cat", new AABBd(-0.3, 0, -0.3, 0.3, 0.7, 0.3),
            "minecraft:drowned", new AABBd(-0.3, 0, -0.3, 0.3, 1.95, 0.3),
            "minecraft:fox", new AABBd(-0.3, 0, -0.3, 0.3, 0.7, 0.3),
            "minecraft:rabbit", new AABBd(-0.201, 0, -0.201, 0.201, 0.5, 0.201),
            "minecraft:zombie", new AABBd(-0.3, 0, -0.3, 0.3, 1.9, 0.3),
            "minecraft:zombie_pigman", new AABBd(-0.3, 0, -0.3, 0.3, 1.95, 0.3)
    );
    /**
     * Newer API identifiers that share dimensions with vanilla forms retain the
     * same entity-local bounds despite their renamed registry keys.
     */
    private static final Map<String, String> IDENTIFIER_ALIASES = Map.of(
            "minecraft:villager_v2", "minecraft:villager",
            "minecraft:zombie_villager_v2", "minecraft:zombie_villager"
    );

    /**
     * Returns a fresh local box for the identifier, or {@code null} when the
     * checked-in source lacks dimensions for that type. The caller must retain
     * its established fallback when this lookup returns {@code null}.
     *
     * @param identifier full entity type identifier
     * @return an independent local box, or {@code null} when dimensions are absent
     */
    static AABBd getBaseAABB(Identifier identifier) {
        var entityId = identifier.toString();
        var stored = ADULT_BOX_OVERRIDES.get(entityId);
        if (stored == null) {
            stored = ENTITY_BOXES.get(IDENTIFIER_ALIASES.getOrDefault(entityId, entityId));
        }
        return stored == null ? null : new AABBd(stored);
    }

    /**
     * Reads and validates the packaged vanilla dimension definitions once.
     * Missing resources and malformed entries fail class initialization with
     * their original cause, rather than silently making every entity humanoid.
     *
     * @return immutable bounds indexed by full entity identifier
     */
    private static Map<String, AABBd> loadEntityBoxes() {
        var boxes = new HashMap<String, AABBd>();
        var resource = Objects.requireNonNull(
                EntityDimensions.class.getResourceAsStream("/entity-data/entity_data.json"),
                "Missing packaged entity dimension data"
        );
        try (var reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            for (var entry : root.entrySet()) {
                var entity = entry.getValue().getAsJsonObject();
                JsonElement aabb = entity.get("aabb");
                if (aabb != null && !aabb.isJsonNull()) {
                    boxes.put(entry.getKey(), parseAABB(entry.getKey(), aabb.getAsString()));
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("Unable to read packaged entity dimension data", exception);
        }
        return Map.copyOf(boxes);
    }

    /**
     * Converts one six-coordinate world-space box into entity-local bounds.
     * The source format records each type at {@code y = 64}; subtracting that
     * reference restores the feet-relative vertical range without altering
     * horizontal offsets. Invalid counts, values, or inverted bounds identify
     * the affected entity in the thrown exception.
     *
     * @param identifier entity identifier owning the serialized bounds
     * @param serialized comma-separated minimum and maximum coordinates
     * @return a validated local box
     * @throws IllegalStateException if the source entry is malformed
     */
    private static AABBd parseAABB(String identifier, String serialized) {
        var coordinates = serialized.split(",", -1);
        if (coordinates.length != 6) {
            throw new IllegalStateException("Expected six AABB coordinates for " + identifier);
        }

        double minX;
        double minY;
        double minZ;
        double maxX;
        double maxY;
        double maxZ;
        try {
            minX = Double.parseDouble(coordinates[0].trim());
            minY = Double.parseDouble(coordinates[1].trim()) - REFERENCE_WORLD_Y;
            minZ = Double.parseDouble(coordinates[2].trim());
            maxX = Double.parseDouble(coordinates[3].trim());
            maxY = Double.parseDouble(coordinates[4].trim()) - REFERENCE_WORLD_Y;
            maxZ = Double.parseDouble(coordinates[5].trim());
        } catch (NumberFormatException exception) {
            throw new IllegalStateException("Invalid AABB coordinate for " + identifier, exception);
        }

        if (!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)
                || minX >= maxX || minY >= maxY || minZ >= maxZ) {
            throw new IllegalStateException("Invalid AABB bounds for " + identifier);
        }
        return new AABBd(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Prevents construction of a stateless dimensions lookup.
     */
    private EntityDimensions() {
    }
}
