package com.huijui.hcl.core.options;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/** Real file and concurrency regressions: options updates must not destroy unrelated game data. */
public final class OptionsStoreRegressionTest {
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("hcl-options-regression-");
        try {
            documentContracts();
            fileContracts(Files.createDirectory(temp.resolve("game")));
            parallelWriters(Files.createDirectory(temp.resolve("parallel")));
            failedCommits(Files.createDirectory(temp.resolve("failure")));
            linkContracts(Files.createDirectory(temp.resolve("links")), temp);
        } finally {
            try (Stream<Path> paths = Files.walk(temp)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
        System.out.println("Options store regressions: " + assertions + " assertions passed.");
    }

    private static void documentContracts() throws Exception {
        String original = "\uFEFFguiScale:2\r\nresourcePacks:[\"世界:[高清].zip\"]\r\n"
                + "key_key.attack:key.mouse.left\r\nunknown:abc:def\r\nmalformed retained\r\n"
                + "duplicate:first\r\nduplicate:last";
        OptionsDocument document = OptionsDocument.fromUtf8(bytes(original));
        equal(original, string(document), "unmodified text preserves BOM, UTF8, CRLF and final newline absence");
        equal("2", document.get("guiScale"), "BOM is not part of the first key");
        equal("last", document.get("duplicate"), "duplicate reads agree with the last serialized value");
        equal("abc:def", document.get("unknown"), "values may contain additional colons");
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put("guiScale", "3");
        String changed = string(document.withChanges(changes));
        equal(original.replace("guiScale:2", "guiScale:3"), changed, "only the requested key changes");
        changes.clear();
        changes.put("duplicate", "same");
        equal(original.replace("duplicate:first", "duplicate:same").replace("duplicate:last", "duplicate:same"),
                string(document.withChanges(changes)), "explicitly changed duplicate keys cannot disagree");
        changes.put("duplicate", null);
        check(!string(document.withChanges(changes)).contains("duplicate:"), "remove drops every duplicate occurrence");
        changes.clear();
        changes.put("added", "new");
        check(string(document.withChanges(changes)).endsWith("duplicate:last\r\nadded:new\r\n"), "appends use existing newline convention");
        OptionsDocument cr = OptionsDocument.fromUtf8(bytes("one:a\rtwo:b\r"));
        equal("one:a\rtwo:c\r", string(cr.withChanges(Map.of("two", "c"))), "old lone-CR files remain intact");
        equal("\uFEFF", string(OptionsDocument.fromUtf8(bytes("\uFEFFfirst:a")).withChanges(singleRemoval("first"))),
                "removing first key retains BOM");
        for (String badKey : new String[]{"", "a:b", "a\nb", "a\rb", "a\0b", "\uFEFFa"}) {
            boolean rejected = false;
            try { document.withChanges(Map.of(badKey, "x")); }
            catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected, "key cannot inject new options lines");
        }
        boolean invalidValue = false;
        try { document.withChanges(Map.of("key", "x\nmalicious:y")); }
        catch (IllegalArgumentException expected) { invalidValue = true; }
        check(invalidValue, "value cannot inject new options lines");
    }

    private static void fileContracts(Path directory) throws Exception {
        Path file = directory.resolve("options.txt");
        OptionsStore store = new OptionsStore(directory);
        check(!store.reload() && !Files.exists(file), "reading absent options does not create or truncate a file");
        store.set("lang", "zh_cn");
        check(store.save(), "first explicit change can create options");
        equal("lang:zh_cn\n", Files.readString(file), "created file contains requested values");
        check(!store.save(), "no dirty keys means no rewrite");
        String original = "guiScale:2\r\nmaxFps:165\r\nkey_key.attack:key.mouse.left\r\nresourcePacks:[\"世界.zip\"]\r\nunknown:a:b";
        Files.writeString(file, original);
        store.reload();
        store.set("guiScale", "3");
        String external = original.replace("maxFps:165", "maxFps:185") + "\r\naddedByGame:yes\r\n";
        Files.writeString(file, external);
        store.save();
        equal(external.replace("guiScale:2", "guiScale:3"), Files.readString(file), "save merges dirty keys into the latest game text");
        store.set("lang", "en_us");
        Files.writeString(file, "guiScale:4\nnewer:value\n");
        check(store.reload(), "external complete replacement reloads");
        equal("en_us", store.get("lang"), "reload retains unapplied local changes");
        equal("value", store.get("newer"), "reload exposes unrelated new options");
        store.save();
        equal("guiScale:4\nnewer:value\nlang:en_us\n", Files.readString(file), "reload and local mutation combine");
        byte[] invalidUtf8 = {(byte) 0xc3, 0x28};
        Files.write(file, invalidUtf8);
        expectIo(store::reload, "invalid UTF8 fails closed");
        equal("4", store.get("guiScale"), "read failure keeps last good options");
        store.set("guiScale", "5");
        expectIo(store::save, "read failure cannot be followed by destructive stale save");
        check(Arrays.equals(invalidUtf8, Files.readAllBytes(file)), "invalid source bytes survive the failed save");
        Files.writeString(file, "guiScale:1\nexternal:retained\n");
        store.save();
        equal("guiScale:5\nexternal:retained\n", Files.readString(file), "pending key survives failure and retries against repaired file");
        byte[] oversized = new byte[OptionsDocument.MAX_BYTES + 1];
        Files.write(file, oversized);
        store.set("lang", "zh_cn");
        expectIo(store::reload, "oversized read rejected");
        expectIo(store::save, "oversized source never overwritten");
        check(Files.size(file) == oversized.length, "oversized original retained");
        Files.writeString(file, "safe:yes\n");
        store.set("lang", "a".repeat(OptionsDocument.MAX_BYTES));
        expectIo(store::save, "oversized proposed output rejected");
        equal("safe:yes\n", Files.readString(file), "output bound failure retains original");
        store.set("lang", "en_us");
        Thread.currentThread().interrupt();
        try { expectIo(store::save, "interrupted save does not publish"); }
        finally { Thread.interrupted(); }
        equal("safe:yes\n", Files.readString(file), "cancellation retains original");
        store.save();
        equal("en_us", newStore(directory).get("lang"), "cancelled dirty update can be retried");
        Files.delete(file);
        Files.createDirectory(file);
        store.set("safe", "no");
        expectIo(store::save, "directory named options.txt is never overwritten");
        check(Files.isDirectory(file), "directory survives");
    }

    private static void parallelWriters(Path directory) throws Exception {
        Files.writeString(directory.resolve("options.txt"), "untouched:世界\nkey_key.forward:key.keyboard.w\n");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        java.util.List<Future<?>> futures = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 48; i++) {
                final int id = i;
                OptionsStore writer = newStore(directory);
                futures.add(pool.submit(() -> {
                    start.await();
                    writer.set("writer" + id, "value" + id);
                    writer.save();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) future.get();
        } finally { pool.shutdownNow(); }
        OptionsStore result = newStore(directory);
        for (int i = 0; i < 48; i++) equal("value" + i, result.get("writer" + i), "parallel stores cannot lose unrelated dirty keys");
        equal("世界", result.get("untouched"), "parallel merging retains existing unicode");
        equal("key.keyboard.w", result.get("key_key.forward"), "parallel merging retains key bindings");
    }

    private static void failedCommits(Path directory) throws Exception {
        Path file = directory.resolve("options.txt");
        Files.writeString(file, "guiScale:2\nunknown:keep\n");
        AtomicBoolean fail = new AtomicBoolean(true);
        OptionsStore store = new OptionsStore(directory, (staging, target) -> {
            if (fail.get()) throw new AtomicMoveNotSupportedException(staging.toString(), target.toString(), "simulated provider limitation");
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        });
        store.reload();
        store.set("guiScale", "4");
        expectIo(store::save, "atomic commit failure is reported");
        equal("guiScale:2\nunknown:keep\n", Files.readString(file), "failed commit never truncates the original");
        try (Stream<Path> files = Files.list(directory)) {
            check(files.noneMatch(path -> path.toString().endsWith(".part")), "failed commit cleans its own staging file");
        }
        fail.set(false);
        check(store.save(), "failed commit keeps dirty keys for retry");
        equal("guiScale:4\nunknown:keep\n", Files.readString(file), "retry publishes complete desired content");
    }

    private static void linkContracts(Path directory, Path root) throws Exception {
        Path outside = root.resolve("outside-options.txt");
        Files.writeString(outside, "secret:untouched\n");
        try { Files.createSymbolicLink(directory.resolve("options.txt"), outside); }
        catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
            System.out.println("Options symlink fixture unavailable on this host.");
            return;
        }
        OptionsStore store = new OptionsStore(directory);
        expectIo(store::reload, "symbolic options leaf is rejected");
        store.set("secret", "changed");
        expectIo(store::save, "symbolic options leaf cannot redirect a save");
        equal("secret:untouched\n", Files.readString(outside), "outside symlink target unchanged");
    }

    private static OptionsStore newStore(Path directory) throws IOException {
        OptionsStore store = new OptionsStore(directory);
        store.reload();
        return store;
    }
    private static Map<String, String> singleRemoval(String key) {
        Map<String, String> changes = new LinkedHashMap<>();
        changes.put(key, null);
        return changes;
    }
    private interface IoOperation { Object run() throws Exception; }
    private static void expectIo(IoOperation operation, String message) throws Exception {
        boolean failed = false;
        try { operation.run(); } catch (IOException expected) { failed = true; }
        check(failed, message);
    }
    private static byte[] bytes(String text) { return text.getBytes(StandardCharsets.UTF_8); }
    private static String string(OptionsDocument document) { return new String(document.toUtf8(), StandardCharsets.UTF_8); }
    private static void equal(Object expected, Object actual, String message) {
        check(java.util.Objects.equals(expected, actual), message + ": " + expected + " != " + actual);
    }
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
}
