package org.allaymc.server.pack.loader;

import org.allaymc.api.pack.PackLoader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * {@code FoxAnimationPackLoader} supplies the built-in Fox animation pack to
 * the pack registry without extracting bundled assets to a server directory.
 * The loader exposes manifest files and transfer bytes from the same retained
 * assets, keeping pack identity consistent between registry parsing and client
 * delivery.
 *
 * <p>
 * The loader reads its fixed manifest, animation, and animation-controller
 * files from the server classpath, then builds a deterministic ZIP archive for
 * hashing and transfer. Entry names are pack-relative, and fixed ordering and
 * timestamps make identical assets produce identical archive bytes. Manifest
 * parsing and client delivery use the same retained byte arrays, so advertised
 * pack identity cannot diverge from transferred files. Missing resources or
 * ZIP construction failures abort pack loading rather than publish an
 * incomplete required pack. Closing the loader leaves already-open streams
 * usable, while returned archive copies cannot mutate the retained payload.
 */
public final class FoxAnimationPackLoader implements PackLoader {

    // RESOURCE_ROOT and PACK_FILES identify source entries and transfer order for this built-in pack.
    /** Classpath directory containing the bundled manifest, animation, and controller assets. */
    private static final String RESOURCE_ROOT = "/fox_animation_pack";
    /** Root-relative manifest, animation, and controller paths in deterministic archive order. */
    private static final List<String> PACK_FILES = List.of(
            "manifest.json",
            "animations/fox_pounce.animation.json",
            "animation_controllers/fox.animation_controllers.json"
    );
    /**
     * Stable diagnostic location for classpath-backed pack resources.
     */
    private static final Path LOCATION = Path.of("classpath", "fox-animation-pack");

    /**
     * Pack-relative entry bytes retained in memory until the owning pack closes this loader.
     */
    private final Map<String, byte[]> files;
    /**
     * Complete deterministic ZIP payload retained for hashing and client transfer.
     */
    private final byte[] archive;

    /**
     * Loads the fixed pack assets and builds their client-transfer archive.
     * Missing classpath entries fail construction, and I/O errors propagate so
     * startup cannot silently omit the required Fox animation pack.
     *
     * @throws IOException if a bundled asset cannot be read or archived
     */
    public FoxAnimationPackLoader() throws IOException {
        var entries = new LinkedHashMap<String, byte[]>();
        for (var file : PACK_FILES) {
            var resource = RESOURCE_ROOT + "/" + file;
            try (var input = FoxAnimationPackLoader.class.getResourceAsStream(resource)) {
                if (input == null) {
                    throw new IOException("Missing bundled Fox animation pack asset: " + resource);
                }
                entries.put(file, input.readAllBytes());
            }
        }
        this.files = Map.copyOf(entries);
        this.archive = createArchive(entries);
    }

    /**
     * Returns the stable classpath diagnostic location for this bundled pack.
     */
    @Override
    public Path getLocation() {
        return LOCATION;
    }

    /**
     * Returns whether the fixed pack contains the requested relative entry name.
     */
    @Override
    public boolean hasFile(String name) {
        return files.containsKey(name);
    }

    /**
     * Opens a retained pack entry, returning {@code null} when the name is absent.
     * The caller owns and must close each returned stream; closing this loader
     * has no effect on already opened in-memory entry streams.
     */
    @Override
    public InputStream getFile(String name) {
        var content = files.get(name);
        return content == null ? null : new ByteArrayInputStream(content);
    }

    /**
     * Returns the empty content key because the bundled archive is not encrypted.
     */
    @Override
    public String getContentKey() {
        return "";
    }

    /**
     * Returns a copy of the complete archive bytes used for hashing and transfer.
     * Callers may modify that copy without changing later reads or the retained digest payload.
     */
    @Override
    public byte[] readAllBytes() {
        return archive.clone();
    }

    /**
     * Ends this loader's lifetime; retained classpath bytes require no external cleanup.
     */
    @Override
    public void close() {
    }

    /**
     * Builds the client ZIP from retained entries in the declared pack-file order.
     *
     * <p>
     * Each ZIP entry receives a fixed timestamp, so identical source assets produce
     * identical archive bytes and stable pack digests across server restarts. The
     * manifest lookup map and transfer archive use the same entry byte arrays, keeping
     * parsed pack identity aligned with what clients receive. The manifest parser reads
     * the retained entries while the registry hashes this archive; rebuilding either
     * representation independently could make advertised metadata disagree with files.
     * ZIP failures propagate to construction, so the registry never publishes a
     * partially generated pack.
     *
     * @throws IOException if the in-memory ZIP cannot be written
     */
    private static byte[] createArchive(Map<String, byte[]> entries) throws IOException {
        var output = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(output)) {
            for (var entry : entries.entrySet()) {
                var zipEntry = new ZipEntry(entry.getKey());
                zipEntry.setTime(0L);
                zip.putNextEntry(zipEntry);
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return output.toByteArray();
    }
}
