package org.allaymc.server.player;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@code AllayNBTFilePlayerStorageIdentityTest} verifies the lightweight identity
 * sidecar independently from player gameplay NBT. These cases protect exact-name
 * matching, alias updates, ambiguity rejection, and missing-file behavior.
 */
class AllayNBTFilePlayerStorageIdentityTest {
    /** Temporary root used for isolated player and identity-index entries. */
    @TempDir
    Path dataDirectory;

    /**
     * Reads a UUID and name from the sidecar while the player file contains
     * deliberately invalid NBT bytes. Successful resolution proves that identity
     * lookup does not deserialize gameplay data.
     */
    @Test
    void uuidAndNameResolutionDoesNotReadPlayerNbt() throws Exception {
        var storage = new AllayNBTFilePlayerStorage(dataDirectory);
        var uuid = UUID.randomUUID();
        Files.writeString(dataDirectory.resolve(uuid + ".nbt"), "not player NBT");
        storage.saveOfflinePlayerIdentity(uuid, "Unearthly", UUID.randomUUID(), 1);

        assertEquals(
                new AllayPlayerStorage.OfflineIdentity(uuid, "Unearthly"),
                storage.readOfflinePlayerIdentity(uuid)
        );
        assertEquals(
                new AllayPlayerStorage.OfflineIdentity(uuid, "Unearthly"),
                storage.readOfflinePlayerIdentity("Unearthly")
        );
        assertNull(storage.readOfflinePlayerIdentity("unearthly"));
    }

    /**
     * Retains a historical exact-name alias after a player changes names. A lookup
     * through either name must return the same UUID with its newest known name.
     */
    @Test
    void renamedPlayerKeepsHistoricalNameMappedToLatestIdentity() throws Exception {
        var storage = new AllayNBTFilePlayerStorage(dataDirectory);
        var uuid = UUID.randomUUID();
        var registryRunId = UUID.randomUUID();
        Files.createFile(dataDirectory.resolve(uuid + ".nbt"));
        storage.saveOfflinePlayerIdentity(uuid, "OldName", registryRunId, 1);
        storage.saveOfflinePlayerIdentity(uuid, "NewName", registryRunId, 2);

        var oldNameLookup = storage.readOfflinePlayerIdentity("OldName");
        var newNameLookup = storage.readOfflinePlayerIdentity("NewName");
        assertEquals(new AllayPlayerStorage.OfflineIdentity(uuid, "NewName"), oldNameLookup);
        assertEquals(oldNameLookup, newNameLookup);
    }

    /**
     * Marks a reused exact name ambiguous after two UUIDs claim it. Neither
     * historical player can then be selected by name, while UUID lookups remain
     * independently resolvable.
     */
    @Test
    void reusedNameIsMarkedAmbiguous() throws Exception {
        var storage = new AllayNBTFilePlayerStorage(dataDirectory);
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var registryRunId = UUID.randomUUID();
        Files.createFile(dataDirectory.resolve(first + ".nbt"));
        Files.createFile(dataDirectory.resolve(second + ".nbt"));
        storage.saveOfflinePlayerIdentity(first, "SharedName", registryRunId, 1);
        storage.saveOfflinePlayerIdentity(second, "SharedName", registryRunId, 2);

        assertNull(storage.readOfflinePlayerIdentity("SharedName"));
        assertEquals(first, storage.readOfflinePlayerIdentity(first).uuid());
        assertEquals(second, storage.readOfflinePlayerIdentity(second).uuid());
    }

    /**
     * Applies a newer name revision before an older queued write. The older write
     * must not replace the current UUID name or create a stale alias afterward.
     */
    @Test
    void staleIdentityWriteCannotReplaceNewerName() throws Exception {
        var storage = new AllayNBTFilePlayerStorage(dataDirectory);
        var uuid = UUID.randomUUID();
        var registryRunId = UUID.randomUUID();
        Files.createFile(dataDirectory.resolve(uuid + ".nbt"));
        storage.saveOfflinePlayerIdentity(uuid, "NewName", registryRunId, 2);
        storage.saveOfflinePlayerIdentity(uuid, "OldName", registryRunId, 1);

        assertEquals("NewName", storage.readOfflinePlayerIdentity(uuid).name());
        assertNull(storage.readOfflinePlayerIdentity("OldName"));
    }

    /**
     * Returns no identity for a UUID with no player file and does not create one.
     * This prevents a read-only lookup from fabricating persistent player data.
     */
    @Test
    void missingUuidDoesNotCreatePlayerData() {
        var storage = new AllayNBTFilePlayerStorage(dataDirectory);
        var uuid = UUID.randomUUID();

        assertNull(storage.readOfflinePlayerIdentity(uuid));
        assertFalse(Files.exists(dataDirectory.resolve(uuid + ".nbt")));
    }
}
