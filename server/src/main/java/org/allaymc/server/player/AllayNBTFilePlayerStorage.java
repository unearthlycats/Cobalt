package org.allaymc.server.player;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.allaymc.api.player.PlayerData;
import org.cloudburstmc.nbt.NbtMap;
import org.cloudburstmc.nbt.NbtUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * {@code AllayNBTFilePlayerStorage} stores each player-data envelope in a UUID-named
 * GZIP NBT file and maintains a small sidecar index for exact player names. The
 * sidecar supports offline identity lookups without decoding gameplay NBT; missing
 * or unreadable main files still yield fresh global-spawn data through the ordinary
 * player-data read API. Files written before the sidecar existed contain no
 * original login name, so UUID lookup can expose those identities with a null name
 * until the player rejoins and contributes a name-index entry.
 *
 * <p>
 * Saving first deletes a leftover backup and moves the current main file to the
 * backup name before writing the replacement. A write failure attempts to move the
 * backup back without replacing an existing target; a partially created main file
 * can therefore prevent restoration and propagate the move failure. Identity-index
 * entries use direct UUID and hashed-name paths rather than one whole-population
 * properties file. Writers serialize association updates and replace each entry
 * atomically when supported; readers never take that write lock.
 *
 * @author daoge_cmd
 */
@Slf4j
public class AllayNBTFilePlayerStorage extends AllayPlayerStorage {
    // These constants identify the lightweight identity-index directory and its reserved ambiguous-name value.
    /** Directory containing lightweight UUID/name index entries. */
    private static final String IDENTITY_INDEX_DIRECTORY_NAME = "identity-index";
    /** Value marking a name that has belonged to multiple UUIDs. */
    private static final String AMBIGUOUS_NAME = "!ambiguous";

    /**
     * {@code dataFolderPath} owns UUID-named player files and the lazily created
     * identity-index subdirectories. The constructor creates only this directory
     * when it is absent.
     */
    protected Path dataFolderPath;
    /**
     * Serializes identity-index writers; identity reads never acquire this monitor.
     * The lock covers only metadata read-modify-write work and is used by background
     * identity persistence, never by synchronous lookup methods.
     */
    private final Object identityIndexWriteLock = new Object();

    /**
     * Creates a file-backed store rooted at the supplied data directory. The
     * constructor creates that directory when absent, requires its parent to exist,
     * and propagates filesystem failures through Lombok's unchecked exception
     * handling.
     */
    @SneakyThrows
    public AllayNBTFilePlayerStorage(Path dataFolderPath) {
        this.dataFolderPath = dataFolderPath;
        if (!Files.exists(dataFolderPath)) Files.createDirectory(dataFolderPath);
    }

    /**
     * Reads the UUID's main GZIP NBT file and decodes its player-data envelope. A
     * missing file or any caught read/decoding failure returns global-spawn
     * defaults; caught failures are logged, and backup files are not consulted.
     */
    @Override
    public PlayerData readPlayerData(UUID uuid) {
        var path = buildPlayerDataFilePath(uuid);
        // A first login has no main file; select the current global spawn defaults without trying to
        // load an unrelated leftover backup.
        if (!Files.exists(path)) return PlayerData.createEmpty();

        try (var reader = NbtUtils.createGZIPReader(Files.newInputStream(path))) {
            return PlayerData.fromNBT((NbtMap) reader.readTag());
        } catch (Throwable e) {
            // An unreadable or malformed main file must not abort this read path; log the failure and
            // return fresh global-spawn data instead.
            log.error("Error while reading player data {}", uuid, e);
            return PlayerData.createEmpty();
        }
    }

    /**
     * Writes a replacement player-data file after moving an existing main file to a
     * backup. Callers must serialize access to the same UUID because these
     * filesystem operations are not protected by a lock.
     *
     * <p>
     * The method deletes an old backup before moving the main file. A caught write
     * failure attempts restoration with a move that does not replace an existing
     * main file, so restoration can itself throw before logging or final backup
     * cleanup. Successful writes delete the backup; the method does not provide an
     * atomic replacement or a success result.
     */
    @SneakyThrows
    @Override
    public void savePlayerData(UUID uuid, PlayerData playerData) {
        var path = buildPlayerDataFilePath(uuid);

        var oldPath = path.resolveSibling(uuid + "_old.nbt");
        if (Files.exists(oldPath)) {
            // Discard an earlier leftover backup before creating this save's backup; the next move uses
            // a distinct path and does not replace an existing target.
            log.warn("Undeleted tmp player data file is found, which may caused by incorrect shutdown. File: {}", oldPath);
            Files.delete(oldPath);
        }

        // Preserve the previous main file before opening the replacement, so a caught write failure
        // has a source for the restoration attempt below.
        var currentFileExists = Files.exists(path);
        if (currentFileExists) Files.move(path, oldPath);

        try (var writer = NbtUtils.createGZIPWriter(Files.newOutputStream(path))) {
            writer.writeTag(playerData.toNBT());
        } catch (Throwable e) {
            if (currentFileExists) {
                // Attempt restoration without replacing the new path. A partial main file may still
                // exist, so this move can fail before logging and final backup cleanup.
                Files.move(oldPath, path);
            }
            log.error("Error while writing player data {}", uuid, e);
        }

        // Release the previous file after writing or a completed recovery attempt; a failed recovery
        // move propagates before reaching this cleanup.
        Files.deleteIfExists(oldPath);
    }

    /**
     * Deletes the UUID's main data file and reports whether it existed. Backup files
     * are left alone, and filesystem failures propagate instead of being converted
     * to a {@code false} result.
     */
    @SneakyThrows
    @Override
    public boolean removePlayerData(UUID uuid) {
        return Files.deleteIfExists(buildPlayerDataFilePath(uuid));
    }

    /**
     * Returns whether the UUID's main data path exists on disk. This check does not
     * validate the NBT contents or treat a leftover backup file as a stored main
     * entry.
     */
    @Override
    public boolean hasPlayerData(UUID uuid) {
        return Files.exists(buildPlayerDataFilePath(uuid));
    }

    /**
     * Returns the UUID and last indexed name when its player file exists. The
     * method reads one UUID sidecar entry and never decompresses or constructs
     * {@link PlayerData} from the gameplay file.
     */
    @Override
    OfflineIdentity readOfflinePlayerIdentity(UUID uuid) {
        if (!hasPlayerData(uuid)) {
            return null;
        }

        var encodedName = readIdentityValue(uuidIdentityPath(uuid));
        var name = encodedName == null ? null : decodeName(identityNameValue(encodedName));
        return new OfflineIdentity(uuid, name);
    }

    /**
     * Resolves an exact sidecar name only when its UUID has an existing player file.
     * An ambiguous association is never assigned to one of its historical UUIDs.
     */
    @Override
    OfflineIdentity readOfflinePlayerIdentity(String name) {
        var nameRecord = readIdentityValue(nameIdentityPath(name));
        if (nameRecord == null) {
            return null;
        }

        var separator = nameRecord.indexOf('\n');
        if (separator < 0 || !nameRecord.substring(0, separator).equals(encodeName(name))) {
            throw new IllegalStateException("Malformed or mismatched player name identity entry");
        }

        var uuidValue = nameRecord.substring(separator + 1);
        if (AMBIGUOUS_NAME.equals(uuidValue)) {
            return null;
        }

        var uuid = UUID.fromString(uuidValue);
        if (!hasPlayerData(uuid)) {
            return null;
        }

        var encodedName = readIdentityValue(uuidIdentityPath(uuid));
        var currentName = encodedName == null ? name : decodeName(identityNameValue(encodedName));
        return new OfflineIdentity(uuid, currentName);
    }

    /**
     * Adds the exact name-to-UUID association and updates the latest name entry.
     * Historical aliases remain indexed; a name associated with another UUID is
     * marked ambiguous so future lookups cannot silently select either identity.
     *
     * <p>
     * This method serializes only index writers while reads remain lock-free.
     * Revision values from one manager lifetime prevent an older queued join write
     * from replacing a newer name when virtual-thread tasks acquire the writer
     * lock out of submission order. Reused names are marked ambiguous before a new
     * UUID association becomes visible, so readers never select the previous owner.
     *
     * @param registryRunId identity-cache lifetime that assigned the revision
     * @param revision increasing write order within that registry lifetime
     */
    @Override
    void saveOfflinePlayerIdentity(UUID uuid, String name, UUID registryRunId, long revision) {
        // Keep read-modify-write updates together so simultaneous joins cannot overwrite one another's index entries.
        synchronized (identityIndexWriteLock) {
            var uuidPath = uuidIdentityPath(uuid);
            var previousIdentity = readIdentityValue(uuidPath);
            if (isOlderIdentityWrite(previousIdentity, registryRunId, revision)) {
                return;
            }

            var namePath = nameIdentityPath(name);
            var encodedName = encodeName(name);
            var existingRecord = readIdentityValue(namePath);
            var existingUuid = readNameAssociation(name, existingRecord);

            // Mark reused names ambiguous before publishing the new UUID's latest name, preventing
            // concurrent readers from observing a transient association to the previous account.
            if (existingUuid != null && !existingUuid.equals(uuid.toString()) && !AMBIGUOUS_NAME.equals(existingUuid)) {
                writeIdentityValue(namePath, encodedName + "\n" + AMBIGUOUS_NAME);
            }

            writeIdentityValue(uuidPath, encodedName + "\n" + registryRunId + "\n" + revision);
            if (existingRecord == null) {
                writeIdentityValue(namePath, encodedName + "\n" + uuid);
            }
        }
    }

    /**
     * Rejects a queued write only when a newer revision from the same registry
     * lifetime has already been published for this UUID. Revisions are ordered
     * within one registry run only; a different run establishes a new ordering
     * domain, and entries without version fields are treated as older.
     *
     * <p>
     * The player manager assigns increasing revisions before submitting virtual
     * thread tasks. Those tasks can acquire the storage writer lock in a different
     * order, so the persisted revision determines whether a late task may replace
     * the latest name or must leave the newer UUID and name associations intact.
     */
    private static boolean isOlderIdentityWrite(String currentIdentity, UUID registryRunId, long revision) {
        if (currentIdentity == null) {
            return false;
        }

        var lines = currentIdentity.split("\n", -1);
        if (lines.length < 3) {
            return false;
        }

        var currentRunId = UUID.fromString(lines[1]);
        var currentRevision = Long.parseLong(lines[2]);
        return currentRunId.equals(registryRunId) && currentRevision >= revision;
    }

    /**
     * Returns the encoded name at the start of a UUID identity entry. Later lines
     * carry write-order metadata and are not part of the name representation.
     */
    private static String identityNameValue(String identityRecord) {
        var separator = identityRecord.indexOf('\n');
        return separator < 0 ? identityRecord : identityRecord.substring(0, separator);
    }

    /**
     * Reads one encoded index value without scanning other identities. Missing
     * entry paths return {@code null}, while unreadable entries fail the lookup
     * instead of being mistaken for unknown players.
     */
    private String readIdentityValue(Path path) {
        if (!Files.exists(path)) {
            return null;
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("Unable to read player identity entry " + path, exception);
        }
    }

    /**
     * Replaces one index entry through a sibling temporary file, preferring atomic
     * movement and falling back only when the filesystem does not support it.
     * Temporary files are created in the target directory so the preferred move
     * stays on one filesystem. If writing or replacement fails, cleanup removes the
     * temporary entry when possible and preserves cleanup failures as suppressed
     * exceptions on the original I/O error. Readers do not wait for this writer;
     * the two name/UUID records are published separately, and name collisions are
     * marked ambiguous before a new UUID association becomes visible.
     */
    private void writeIdentityValue(Path path, String value) {
        Path temporaryPath = null;
        try {
            Files.createDirectories(path.getParent());
            temporaryPath = Files.createTempFile(path.getParent(), path.getFileName().toString(), ".tmp");
            Files.writeString(temporaryPath, value, StandardCharsets.UTF_8);
            try {
                Files.move(temporaryPath, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                // Preserve replacement behavior on filesystems that reject an atomic move.
                Files.move(temporaryPath, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            if (temporaryPath != null) {
                try {
                    Files.deleteIfExists(temporaryPath);
                } catch (IOException cleanupException) {
                    exception.addSuppressed(cleanupException);
                }
            }
            throw new UncheckedIOException("Unable to write player identity entry " + path, exception);
        }
    }

    /**
     * Reads the UUID recorded by a name entry and rejects a hash-path mismatch.
     * The exact encoded name check prevents a digest collision from assigning one
     * player's identity to a different requested spelling.
     */
    private static String readNameAssociation(String name, String nameRecord) {
        if (nameRecord == null) {
            return null;
        }
        var separator = nameRecord.indexOf('\n');
        if (separator < 0 || !nameRecord.substring(0, separator).equals(encodeName(name))) {
            throw new IllegalStateException("Malformed or mismatched player name identity entry");
        }
        return nameRecord.substring(separator + 1);
    }

    /**
     * Encodes a name as URL-safe Base64 so arbitrary UTF-8 names remain one
     * unambiguous properties-key segment without case folding.
     */
    private static String encodeName(String name) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(name.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodes the exact UTF-8 name stored in an index value or key.
     */
    private static String decodeName(String encodedName) {
        return new String(Base64.getUrlDecoder().decode(encodedName), StandardCharsets.UTF_8);
    }

    /**
     * Returns the direct path containing the latest name for a UUID.
     */
    private Path uuidIdentityPath(UUID uuid) {
        return dataFolderPath.resolve(IDENTITY_INDEX_DIRECTORY_NAME)
                .resolve("uuid")
                .resolve(uuid + ".name");
    }

    /**
     * Returns a fixed-length hashed path for one exact name association.
     */
    private Path nameIdentityPath(String name) {
        return dataFolderPath.resolve(IDENTITY_INDEX_DIRECTORY_NAME)
                .resolve("name")
                .resolve(hashName(name) + ".identity");
    }

    /**
     * Hashes the UTF-8 name for a bounded path; readers verify the stored exact
     * name before accepting a value from the digest-selected entry.
     */
    private static String hashName(String name) {
        try {
            var digest = MessageDigest.getInstance("SHA-256").digest(name.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            // Java requires SHA-256; fail rather than collapsing distinct names onto a fallback path.
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }

    /**
     * Returns the main NBT path derived from the supplied player UUID.
     */
    protected Path buildPlayerDataFilePath(UUID uuid) {
        return dataFolderPath.resolve(uuid.toString() + ".nbt");
    }
}
