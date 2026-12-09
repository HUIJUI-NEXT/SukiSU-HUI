package com.huijui.hcl.core.launch;

import com.huijui.hcl.core.options.OptionsDocument;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A bounded, reversible game workload target; this is not an FPS guarantee. */
public final class PerformanceOptions {
    private static final int MAX_BYTES = 1024 * 1024;
    private static final Pattern RELEASE = Pattern.compile("^(\\d+)\\.(\\d+)(?:\\.\\d+)?(?:-(?:pre|rc|snapshot).*)?$");
    private static final Pattern SNAPSHOT = Pattern.compile("^(\\d{2})w(\\d{2})[a-z]$");

    private PerformanceOptions() { }

    public static int renderDistance(long ramMiB) {
        return ramMiB <= 0 || ramMiB <= 4096 ? 4 : ramMiB <= 8192 ? 6 : 8;
    }

    public static int normalizeTargetFps(int targetFps) {
        return targetFps < 60 ? 60 : Math.min(260, targetFps);
    }

    public static boolean usesLegacyOptions(String version) {
        Matcher snapshot = SNAPSHOT.matcher(version == null ? "" : version);
        if (snapshot.matches()) {
            int year = Integer.parseInt(snapshot.group(1));
            return year < 13 || year == 13 && Integer.parseInt(snapshot.group(2)) < 38;
        }
        Matcher release = RELEASE.matcher(version == null ? "" : version);
        if (!release.matches()) return false;
        try { return Integer.parseInt(release.group(1)) == 1 && Integer.parseInt(release.group(2)) <= 6; }
        catch (NumberFormatException ignored) { return false; }
    }

    private static boolean knownModernOptions(String version) {
        String id = version == null ? "" : version;
        return (RELEASE.matcher(id).matches() || SNAPSHOT.matcher(id).matches()) && !usesLegacyOptions(id);
    }

    private static boolean supportsSimulation(String version) {
        Matcher release = RELEASE.matcher(version == null ? "" : version);
        if (!release.matches()) return false;
        try {
            int major = Integer.parseInt(release.group(1));
            int minor = Integer.parseInt(release.group(2));
            return major == 1 && minor >= 18 || major >= 26;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    /** Does not change any existing nonempty options file, including modpack presets. */
    public static synchronized boolean initialize(Path gameDirectory, String version, long ramMiB) throws IOException {
        return initialize(gameDirectory, version, ramMiB, 60);
    }

    public static synchronized boolean initialize(Path gameDirectory, String version, long ramMiB, int targetFps) throws IOException {
        Path options = checkedOptions(gameDirectory);
        if (Files.exists(options, LinkOption.NOFOLLOW_LINKS) && Files.size(options) != 0) return false;
        byte[] before = read(options);
        Map<String, String> values = values(decode(before), version, ramMiB, targetFps);
        // A create-only publish protects another initializer and an externally supplied preset.
        if (!Files.exists(options, LinkOption.NOFOLLOW_LINKS)) {
            Files.write(options, patch("", values).getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        } else {
            publish(options, before, patch("", values).getBytes(StandardCharsets.UTF_8));
        }
        return true;
    }

    /** A complete original backup is written and closed before options change. */
    public static synchronized Change apply(Path gameDirectory, String version, long ramMiB) throws IOException {
        return apply(gameDirectory, version, ramMiB, 60);
    }

    public static synchronized Change apply(Path gameDirectory, String version, long ramMiB, int targetFps) throws IOException {
        Path options = checkedOptions(gameDirectory);
        byte[] before = read(options);
        String original = decode(before);
        Map<String, String> values = values(original, version, ramMiB, targetFps);
        byte[] after = patch(original, values).getBytes(StandardCharsets.UTF_8);
        if (java.util.Arrays.equals(before, after)) return new Change(options, null, values, original);
        Path backup = Files.createTempFile(options.getParent(), "options.hcl-before-performance-", ".bak");
        Files.write(backup, before, StandardOpenOption.TRUNCATE_EXISTING);
        publish(options, before, after);
        return new Change(options, backup, values, original);
    }

    private static Map<String, String> values(String original, String version, long ramMiB, int targetFps) throws IOException {
        Map<String, String> old = parse(original);
        Map<String, String> values = new LinkedHashMap<>();
        boolean modern = knownModernOptions(version);
        if (usesLegacyOptions(version) || !modern && old.containsKey("fpsLimit") && old.containsKey("viewDistance")) {
            // 1.0–1.6 use enumerated frame limits and view distances, not numeric FPS/chunks.
            values.put("fpsLimit", "0");
            values.put("viewDistance", "3".equals(old.get("viewDistance")) ? "3" : "2");
            return values;
        }
        if (modern || old.containsKey("maxFps")) values.put("maxFps", Integer.toString(normalizeTargetFps(targetFps)));
        if (modern || old.containsKey("renderDistance")) {
            values.put("renderDistance", lowerInt(old.get("renderDistance"), renderDistance(ramMiB)));
        }
        if (supportsSimulation(version) || old.containsKey("simulationDistance")) {
            values.put("simulationDistance", lowerInt(old.get("simulationDistance"), 5));
        }
        // Only tune these when the game itself already serialized them. Newer versions changed
        // graphics enums; never inject graphicsMode, fancyGraphics, clouds or a mod config.
        if (old.containsKey("entityDistanceScaling")) {
            try {
                double previous = Double.parseDouble(old.get("entityDistanceScaling"));
                if (Double.isFinite(previous) && previous > 0.75) values.put("entityDistanceScaling", "0.75");
            } catch (NumberFormatException ignored) { }
        }
        return values;
    }

    private static String lowerInt(String previous, int target) {
        try {
            int value = Integer.parseInt(previous);
            if (value > 0 && value < target) return previous;
        } catch (NumberFormatException ignored) { }
        return Integer.toString(target);
    }

    private static Map<String, String> parse(String text) throws IOException {
        return OptionsDocument.fromUtf8(text.getBytes(StandardCharsets.UTF_8)).values();
    }

    /** Shares the normal options editor's BOM/newline preservation and output size bound. */
    private static String patch(String original, Map<String, String> replacements) throws IOException {
        OptionsDocument document = OptionsDocument.fromUtf8(original.getBytes(StandardCharsets.UTF_8));
        return new String(document.withChanges(replacements).toUtf8(), StandardCharsets.UTF_8);
    }

    private static Path checkedOptions(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) throw new IOException("Game directory does not exist");
        Path options = directory.toRealPath().resolve("options.txt");
        if (Files.isSymbolicLink(options) || Files.exists(options, LinkOption.NOFOLLOW_LINKS) && !Files.isRegularFile(options)) {
            throw new IOException("options.txt must be a regular file");
        }
        return options;
    }

    private static byte[] read(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return new byte[0];
        if (Files.size(path) > MAX_BYTES) throw new IOException("options.txt exceeds 1 MiB");
        try (java.io.InputStream stream = Files.newInputStream(path)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (bytes.size() + count > MAX_BYTES) throw new IOException("options.txt exceeds 1 MiB");
                bytes.write(buffer, 0, count);
            }
            return bytes.toByteArray();
        }
    }

    private static String decode(byte[] bytes) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static void publish(Path options, byte[] expected, byte[] next) throws IOException {
        Path staging = Files.createTempFile(options.getParent(), ".hcl-options-", ".part");
        try {
            Files.write(staging, next, StandardOpenOption.TRUNCATE_EXISTING);
            if (Files.isSymbolicLink(options) || !java.util.Arrays.equals(expected, read(options))) {
                throw new IOException("Game options changed; close the game and try again");
            }
            try {
                Files.move(staging, options, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                // A filesystem without atomic replacement is not safe for automatic tuning.
                throw new IOException("Storage does not support safe options replacement", e);
            }
        } finally {
            Files.deleteIfExists(staging);
        }
    }

    public static final class Change {
        public final Path options;
        public final Path backup;
        public final Map<String, String> applied;
        private final String original;

        private Change(Path options, Path backup, Map<String, String> applied, String original) {
            this.options = options;
            this.backup = backup;
            this.applied = Collections.unmodifiableMap(new LinkedHashMap<>(applied));
            this.original = original;
        }

        /** Only undo our still-matching values; never overwrite later game/user changes. */
        public void undo() throws IOException {
            synchronized (PerformanceOptions.class) {
                if (Files.isSymbolicLink(options) || !Files.isRegularFile(options, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("options.txt is missing or is no longer a regular file");
                }
                byte[] before = read(options);
                Map<String, String> current = parse(decode(before));
                Map<String, String> old = parse(original);
                Map<String, String> restore = new LinkedHashMap<>();
                for (Map.Entry<String, String> entry : applied.entrySet()) {
                    if (entry.getValue().equals(current.get(entry.getKey()))) restore.put(entry.getKey(), old.get(entry.getKey()));
                }
                publish(options, before, patch(decode(before), restore).getBytes(StandardCharsets.UTF_8));
            }
        }
    }
}
