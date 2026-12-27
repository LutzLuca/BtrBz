package com.github.lutzluca.btrbz.data.neu;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/**
 * Bounded, deterministic reader over a downloaded NotEnoughUpdates repository ZIP archive.
 * Enforces entry-count, single-entry, and aggregate decompressed-byte budgets, strips the
 * GitHub root wrapper directory safely, and rejects path traversal or duplicate normalized paths.
 */
public final class NeuArchiveZip implements AutoCloseable {

    public static final int DEFAULT_MAX_ENTRIES = 100_000;
    public static final long DEFAULT_MAX_ENTRY_BYTES = 4L * 1024 * 1024;
    public static final long DEFAULT_MAX_TOTAL_READ_BYTES = 128L * 1024 * 1024;

    private static final Set<String> KNOWN_TOP_LEVEL_ROOTS = Set.of(
        "items",
        "itemsOverlay",
        "constants",
        "mining",
        "mobs",
        "LICENSE",
        "README.md");

    private final ZipFile zipFile;
    private final long maxEntryBytes;
    private final long maxTotalReadBytes;
    private final Map<String, ZipEntry> entriesByPath;
    private final List<String> itemJsonPaths;
    private final Map<String, List<OverlayEntry>> overlaysByNeuId;

    private long totalBytesRead;
    private boolean closed;

    public record OverlayEntry(int dataVersion, String path, ZipEntry entry) {}

    public NeuArchiveZip(Path zipPath) throws IOException {
        this(zipPath, DEFAULT_MAX_ENTRIES, DEFAULT_MAX_ENTRY_BYTES, DEFAULT_MAX_TOTAL_READ_BYTES);
    }

    NeuArchiveZip(
        Path zipPath,
        int maxEntries,
        long maxEntryBytes,
        long maxTotalReadBytes
    ) throws IOException {
        Objects.requireNonNull(zipPath, "zipPath");
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive");
        }
        if (maxEntryBytes <= 0) {
            throw new IllegalArgumentException("maxEntryBytes must be positive");
        }
        if (maxTotalReadBytes <= 0) {
            throw new IllegalArgumentException("maxTotalReadBytes must be positive");
        }

        this.maxEntryBytes = maxEntryBytes;
        this.maxTotalReadBytes = maxTotalReadBytes;
        this.zipFile = new ZipFile(zipPath.toFile(), StandardCharsets.UTF_8);

        try {
            var indexed = indexZip(this.zipFile, maxEntries);
            this.entriesByPath = indexed.entriesByPath();
            this.itemJsonPaths = indexed.itemJsonPaths();
            this.overlaysByNeuId = indexed.overlaysByNeuId();
        } catch (IOException | RuntimeException err) {
            try {
                this.zipFile.close();
            } catch (IOException suppressed) {
                err.addSuppressed(suppressed);
            }
            throw err;
        }
    }

    public int entryCount() {
        return this.entriesByPath.size();
    }

    public Map<String, ZipEntry> entriesByPath() {
        return this.entriesByPath;
    }

    public List<String> itemJsonPaths() {
        return this.itemJsonPaths;
    }

    public Map<String, List<OverlayEntry>> overlaysByNeuId() {
        return this.overlaysByNeuId;
    }

    public Optional<ZipEntry> entry(String normalizedPath) {
        if (normalizedPath == null || normalizedPath.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.entriesByPath.get(normalizedPath));
    }

    public byte[] readEntryBytes(ZipEntry entry) throws IOException {
        Objects.requireNonNull(entry, "entry");
        if (this.closed) {
            throw new IOException("NEU archive is already closed");
        }

        long declaredSize = entry.getSize();
        if (declaredSize > this.maxEntryBytes) {
            throw new IOException(
                "NEU archive entry '" + entry.getName() + "' exceeds maximum size of "
                    + this.maxEntryBytes + " bytes (" + declaredSize + " bytes)");
        }
        if (declaredSize > 0 && this.totalBytesRead + declaredSize > this.maxTotalReadBytes) {
            throw new IOException(
                "Reading NEU archive entry '" + entry.getName()
                    + "' would exceed aggregate budget of " + this.maxTotalReadBytes + " bytes");
        }

        try (InputStream stream = this.zipFile.getInputStream(entry)) {
            var out = new ByteArrayOutputStream(
                declaredSize > 0 && declaredSize <= 65_536 ? (int) declaredSize : 4096);
            byte[] buf = new byte[8192];
            long entryBytes = 0;
            int read;
            while ((read = stream.read(buf)) >= 0) {
                if (read == 0) {
                    continue;
                }
                entryBytes += read;
                if (entryBytes > this.maxEntryBytes) {
                    throw new IOException(
                        "NEU archive entry '" + entry.getName() + "' exceeds maximum size of "
                            + this.maxEntryBytes + " bytes");
                }
                this.totalBytesRead += read;
                if (this.totalBytesRead > this.maxTotalReadBytes) {
                    throw new IOException(
                        "NEU archive aggregate decompressed read budget exceeded ("
                            + this.maxTotalReadBytes + " bytes)");
                }
                out.write(buf, 0, read);
            }
            return out.toByteArray();
        }
    }

    public String readEntryUtf8(ZipEntry entry) throws IOException {
        return new String(this.readEntryBytes(entry), StandardCharsets.UTF_8);
    }

    public Optional<String> readOptionalUtf8(String normalizedPath) throws IOException {
        var entry = this.entriesByPath.get(normalizedPath);
        if (entry == null) {
            return Optional.empty();
        }
        return Optional.of(this.readEntryUtf8(entry));
    }

    public NeuAttribution readAttribution(String commit) throws IOException {
        String licenseText = this.readOptionalUtf8("LICENSE").orElse(null);
        return NeuAttribution.forCommit(commit, licenseText);
    }

    public long totalBytesRead() {
        return this.totalBytesRead;
    }

    @Override
    public void close() throws IOException {
        if (this.closed) {
            return;
        }
        this.closed = true;
        this.zipFile.close();
    }

    private static IndexedArchive indexZip(ZipFile zip, int maxEntries) throws IOException {
        var rawFileEntries = new ArrayList<RawEntry>();
        @Nullable
        String commonTopDir = null;
        boolean hasCommonTopDir = true;
        int totalSeen = 0;

        var enumeration = zip.entries();
        while (enumeration.hasMoreElements()) {
            totalSeen++;
            if (totalSeen > maxEntries) {
                throw new IOException("NEU archive exceeds maximum entry count of " + maxEntries);
            }

            ZipEntry entry = enumeration.nextElement();
            if (entry.isDirectory()) {
                continue;
            }

            String validated = validateRawPath(entry.getName());
            int firstSlash = validated.indexOf('/');
            if (firstSlash <= 0) {
                hasCommonTopDir = false;
            } else {
                String topSegment = validated.substring(0, firstSlash);
                if (KNOWN_TOP_LEVEL_ROOTS.contains(topSegment)) {
                    hasCommonTopDir = false;
                } else if (commonTopDir == null) {
                    commonTopDir = topSegment;
                } else if (!commonTopDir.equals(topSegment)) {
                    hasCommonTopDir = false;
                }
            }
            rawFileEntries.add(new RawEntry(validated, entry));
        }

        @Nullable
        String prefixToStrip = hasCommonTopDir && commonTopDir != null ? commonTopDir + "/" : null;
        var entriesByPath = new TreeMap<String, ZipEntry>();
        var itemJsonPaths = new ArrayList<String>();
        var overlaysByNeuId = new LinkedHashMap<String, List<OverlayEntry>>();

        for (var raw : rawFileEntries) {
            String normalized = prefixToStrip != null
                ? raw.path().substring(prefixToStrip.length())
                : raw.path();
            if (normalized.isEmpty()) {
                throw new IOException("Invalid empty normalized path for archive entry: " + raw.path());
            }
            if (entriesByPath.put(normalized, raw.entry()) != null) {
                throw new IOException("Duplicate normalized archive path: " + normalized);
            }
        }

        for (var mapEntry : entriesByPath.entrySet()) {
            String path = mapEntry.getKey();
            ZipEntry entry = mapEntry.getValue();

            if (path.startsWith("items/") && path.endsWith(".json") && path.indexOf('/', "items/".length()) < 0) {
                itemJsonPaths.add(path);
                continue;
            }

            if (path.startsWith("itemsOverlay/") && path.endsWith(".snbt")) {
                parseOverlayPath(path, entry, overlaysByNeuId);
            }
        }

        overlaysByNeuId.replaceAll((_, list) -> List.copyOf(list));
        return new IndexedArchive(
            Collections.unmodifiableMap(entriesByPath),
            List.copyOf(itemJsonPaths),
            Collections.unmodifiableMap(overlaysByNeuId));
    }

    private static void parseOverlayPath(
        String path,
        ZipEntry entry,
        Map<String, List<OverlayEntry>> overlaysByNeuId
    ) {
        String relative = path.substring("itemsOverlay/".length());
        int separator = relative.indexOf('/');
        if (separator <= 0 || separator >= relative.length() - ".snbt".length() - 1) {
            return;
        }
        String versionSegment = relative.substring(0, separator);
        for (int i = 0; i < versionSegment.length(); i++) {
            char ch = versionSegment.charAt(i);
            if (ch < '0' || ch > '9') {
                return;
            }
        }
        int dataVersion;
        try {
            dataVersion = Integer.parseInt(versionSegment);
        } catch (NumberFormatException _) {
            return;
        }
        String neuId = relative.substring(separator + 1, relative.length() - ".snbt".length());
        if (neuId.isEmpty() || neuId.indexOf('/') >= 0) {
            return;
        }
        overlaysByNeuId.computeIfAbsent(neuId, _ -> new ArrayList<>())
            .add(new OverlayEntry(dataVersion, path, entry));
    }

    private static String validateRawPath(String rawName) throws IOException {
        if (rawName == null || rawName.isEmpty()) {
            throw new IOException("NEU archive contains an empty entry path");
        }
        if (rawName.indexOf('\\') >= 0 || rawName.indexOf('\0') >= 0 || rawName.startsWith("/")) {
            throw new IOException("Unsafe NEU archive entry path: " + rawName);
        }

        int start = 0;
        int len = rawName.length();
        while (start <= len) {
            int slash = rawName.indexOf('/', start);
            int end = slash < 0 ? len : slash;
            String segment = rawName.substring(start, end);
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IOException("Unsafe NEU archive entry path: " + rawName);
            }
            if (slash < 0) {
                break;
            }
            start = slash + 1;
        }
        return rawName;
    }

    private record RawEntry(String path, ZipEntry entry) {}

    private record IndexedArchive(
        Map<String, ZipEntry> entriesByPath,
        List<String> itemJsonPaths,
        Map<String, List<OverlayEntry>> overlaysByNeuId
    ) {}
}
