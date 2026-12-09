package com.huijui.hcl.core;

import com.huijui.hcl.core.launch.PerformanceOptions;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** File contracts for mobile workload targets, including safe undo and preset preservation. */
public final class PerformanceOptionsRegressionTest {
    private static int assertions;
    private static void check(boolean condition, String name) {
        assertions++;
        if (!condition) throw new AssertionError(name);
    }
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("hcl-performance-");
        Path options = directory.resolve("options.txt");
        check(PerformanceOptions.initialize(directory, "1.21.11", 6144), "new options initialized");
        String defaults = Files.readString(options);
        check(defaults.contains("maxFps:60\n"), "60 is a target cap, not a measurement");
        check(defaults.contains("renderDistance:6\n"), "RAM-aware view distance");
        check(defaults.contains("simulationDistance:5\n"), "modern simulation workload");
        check(!defaults.contains("graphicsMode"), "no legacy graphics enum injected");
        check(!PerformanceOptions.initialize(directory, "1.21.11", 16384), "existing options untouched");
        check(Files.readString(options).equals(defaults), "initializer is nondestructive");

        String original = "version:5000\r\nrenderDistance:20\r\nsimulationDistance:12\r\nmaxFps:144\r\n"
                + "entityDistanceScaling:1.5\r\nkey_key.attack:key.mouse.left\r\nresourcePacks:[\"世界.zip\"]\r\n"
                + "unknown:abc:def\r\nmalformed retained\r\npreferredGraphicsBackend:\"vulkan\"";
        Files.writeString(options, original);
        PerformanceOptions.Change change = PerformanceOptions.apply(directory, "26.1", 8192);
        check(change.backup != null && Files.readString(change.backup).equals(original), "complete original backed up");
        String tuned = Files.readString(options);
        check(tuned.contains("renderDistance:6\r\nsimulationDistance:5\r\nmaxFps:60\r\n"), "workload targets applied");
        check(tuned.contains("entityDistanceScaling:0.75\r\n"), "existing entity distance bounded");
        check(tuned.endsWith("preferredGraphicsBackend:\"vulkan\""), "backend and final newline preserved");
        check(tuned.contains("unknown:abc:def\r\nmalformed retained\r\n"), "unknown and malformed lines preserved");
        check(tuned.contains("resourcePacks:[\"世界.zip\"]"), "UTF8 and resource packs preserved");
        // Changes made in-game after applying the plan must survive Undo.
        Files.writeString(options, tuned.replace("renderDistance:6", "renderDistance:10") + "\r\nfov:0.6\r\n");
        change.undo();
        String restored = Files.readString(options);
        check(restored.contains("renderDistance:10\r\n"), "later user setting wins over undo");
        check(restored.contains("maxFps:144\r\n"), "unchanged target restored");
        check(restored.contains("entityDistanceScaling:1.5\r\n"), "entity target restored");
        check(restored.contains("fov:0.6\r\n"), "new unrelated options survive undo");

        Files.writeString(options, "renderDistance:2\nsimulationDistance:4\nentityDistanceScaling:0.5\nmaxFps:60\n");
        PerformanceOptions.Change already = PerformanceOptions.apply(directory, "1.21", 8192);
        check(already.backup == null, "already light settings are not raised or rewritten");
        Files.writeString(options, "renderDistance:12\nrenderDistance:18\n");
        PerformanceOptions.apply(directory, "unknown-snapshot", 4096);
        String duplicate = Files.readString(options);
        check(duplicate.equals("renderDistance:4\nrenderDistance:4\n"), "duplicates consistent, unknown schema not guessed");
        Files.write(options, new byte[]{(byte) 0xff});
        boolean badUtf8 = false;
        try { PerformanceOptions.apply(directory, "1.21", 8192); } catch (java.io.IOException expected) { badUtf8 = true; }
        check(badUtf8 && Files.size(options) == 1, "invalid UTF8 fails without overwriting");
        Files.write(options, new byte[1024 * 1024 + 1]);
        boolean bounded = false;
        try { PerformanceOptions.apply(directory, "1.21", 8192); } catch (java.io.IOException expected) { bounded = true; }
        check(bounded, "oversized options rejected");
        Files.delete(options);
        Files.createDirectory(options);
        boolean directoryRejected = false;
        try { PerformanceOptions.apply(directory, "1.21", 8192); } catch (java.io.IOException expected) { directoryRejected = true; }
        check(directoryRejected && Files.isDirectory(options), "directory cannot be overwritten");
        check(PerformanceOptions.renderDistance(0) == 4 && PerformanceOptions.renderDistance(4096) == 4
                && PerformanceOptions.renderDistance(8192) == 6 && PerformanceOptions.renderDistance(16384) == 8,
                "RAM boundaries and unknown-memory fallback");
        Files.delete(options);
        Files.writeString(options, "renderDistance:16\nmaxFps:240\n");
        PerformanceOptions.Change removed = PerformanceOptions.apply(directory, "1.21.11", 4096);
        Files.delete(options);
        boolean undoMissing = false;
        try { removed.undo(); } catch (java.io.IOException expected) { undoMissing = true; }
        check(undoMissing && !Files.exists(options) && Files.isRegularFile(removed.backup),
                "undo never recreates deleted options, original backup remains");
        for (int fps : new int[]{60, 90, 120, 144, 165, 185, 240, 260}) {
            for (String version : new String[]{"1.0", "1.1", "1.2.5", "1.3.2", "1.4.7", "1.5.2", "1.6.4", "13w37b"}) {
                Files.writeString(options, "viewDistance:0\nfpsLimit:2\nkey_key.jump:57\n");
                PerformanceOptions.apply(directory, version, 8192, fps);
                String old = Files.readString(options);
                check(old.equals("viewDistance:2\nfpsLimit:0\nkey_key.jump:57\n"), version + ": legacy schema " + fps);
            }
            for (String version : new String[]{"13w38a", "1.7.2", "1.8.9", "1.9.4", "1.10.2", "1.11.2", "1.12.2",
                    "1.13.2", "1.14.4", "1.15.2", "1.16.5", "1.17.1", "1.18.2", "1.19.4", "1.20.6", "1.21.11",
                    "26.1", "26.2", "26.3", "26.4-pre-2"}) {
                Files.writeString(options, "renderDistance:16\nmaxFps:30\nkey_key.jump:key.keyboard.space\n");
                PerformanceOptions.apply(directory, version, 8192, fps);
                String modern = Files.readString(options);
                check(modern.contains("maxFps:" + fps + "\n") && modern.contains("renderDistance:6\n")
                        && modern.contains("key_key.jump:key.keyboard.space\n") && !modern.contains("fpsLimit:"),
                        version + ": exact modern target " + fps);
            }
        }
        Files.writeString(options, "customFormat:retained\n");
        check(PerformanceOptions.apply(directory, "custom-unknown", 8192, 185).backup == null,
                "unknown schema without known keys untouched");
        Files.writeString(options, "viewDistance:3\nfpsLimit:0\n");
        check(PerformanceOptions.apply(directory, "1.0", 8192, 185).backup == null, "legacy Tiny and highest mode retained");
        check(PerformanceOptions.normalizeTargetFps(119) == 119 && PerformanceOptions.normalizeTargetFps(185) == 185
                && PerformanceOptions.normalizeTargetFps(-1) == 60 && PerformanceOptions.normalizeTargetFps(1000) == 260,
                "high-refresh target bounded without silently reducing 120+ devices to 60");
        textAndOutputBounds(directory, options);
        System.out.println("Performance options: " + assertions + " assertions passed; device FPS not measured.");
    }

    private static void textAndOutputBounds(Path directory, Path options) throws Exception {
        String original = "\uFEFFmaxFps:240\rrenderDistance:12\rresourcePacks:[\"世界.zip\"]\runknown:a:b\r";
        Files.writeString(options, original);
        PerformanceOptions.Change change = PerformanceOptions.apply(directory, "1.17.1", 4096, 120);
        String expected = original.replace("maxFps:240", "maxFps:120").replace("renderDistance:12", "renderDistance:4");
        check(Files.readString(options).equals(expected), "BOM and lone-CR tuning preserves resource packs and unknown lines");
        check(Files.readString(change.backup).equals(original), "BOM and lone-CR backup is byte complete");
        change.undo();
        check(Files.readString(options).equals(original), "BOM and lone-CR undo restores only changed values");

        String full = "unknown:" + "a".repeat(1024 * 1024 - "unknown:".length() - 1) + "\n";
        Files.writeString(options, full);
        long backupsBefore;
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            backupsBefore = files.filter(path -> path.getFileName().toString().endsWith(".bak")).count();
        }
        boolean refused = false;
        try { PerformanceOptions.apply(directory, "1.21.11", 4096, 120); }
        catch (java.io.IOException expectedFailure) { refused = true; }
        check(refused, "tuning rejects an output that would exceed its own 1 MiB read limit");
        check(Files.readString(options).equals(full), "oversized proposed output preserves the complete source");
        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
            check(files.filter(path -> path.getFileName().toString().endsWith(".bak")).count() == backupsBefore,
                    "output bound is checked before creating a redundant backup");
        }
    }
}
