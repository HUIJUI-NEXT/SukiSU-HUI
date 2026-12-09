package com.huijui.hcl.core;

import com.huijui.hcl.core.storage.MissingFileImporter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/** Upgrade-copy regressions: sources and existing product data are always preserved. */
public final class LegacyImportRegressionTest {
    private static int checks;
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempDirectory("hcl-legacy-import-");
        try {
            Path source = Files.createDirectories(temp.resolve("FCL/control"));
            Path target = Files.createDirectories(temp.resolve("HCL/control"));
            Files.createDirectories(source.resolve("styles"));
            Files.createDirectories(source.resolve("input"));
            Files.write(source.resolve("old-name.json"), "legacy-layout".getBytes(StandardCharsets.UTF_8));
            Files.write(source.resolve("existing.json"), "older-layout".getBytes(StandardCharsets.UTF_8));
            Files.write(source.resolve("styles/button_styles.json"), "old-button-style".getBytes(StandardCharsets.UTF_8));
            Files.write(source.resolve("input/input_text.json"), "old-quick-input".getBytes(StandardCharsets.UTF_8));
            Files.write(target.resolve("existing.json"), "new-layout".getBytes(StandardCharsets.UTF_8));
            Files.createDirectories(target.resolve("styles"));
            Files.write(target.resolve("styles/button_styles.json"), "new-button-style".getBytes(StandardCharsets.UTF_8));
            MissingFileImporter.Result first = MissingFileImporter.importMissing(source.toFile(), target.toFile(),
                    relative -> relative.toString().equals("old-name.json") ? relative.resolveSibling("old-uuid.json") : relative, null);
            check(first.copied().size() == 2, "copies missing layout and quick input only");
            check(read(target.resolve("old-uuid.json")).equals("legacy-layout"), "legacy filename can map to stable UUID without later overwrite");
            check(read(target.resolve("existing.json")).equals("new-layout"), "existing product layout wins");
            check(read(target.resolve("styles/button_styles.json")).equals("new-button-style"), "existing product style file wins");
            check(read(target.resolve("input/input_text.json")).equals("old-quick-input"), "quick-input dependency copied");
            check(read(source.resolve("existing.json")).equals("older-layout"), "legacy source untouched");
            MissingFileImporter.Result repeat = MissingFileImporter.importMissing(source.toFile(), target.toFile(),
                    relative -> relative.toString().equals("old-name.json") ? relative.resolveSibling("old-uuid.json") : relative, null);
            check(repeat.copied().isEmpty(), "successful retry is idempotent");
            Files.write(source.resolve("retry.json"), "complete-value".getBytes(StandardCharsets.UTF_8));
            AtomicBoolean fail = new AtomicBoolean(true);
            MissingFileImporter.Copier copier = (file, pending) -> {
                if (file.getFileName().toString().equals("retry.json") && fail.get()) {
                    Files.write(pending, "partial".getBytes(StandardCharsets.UTF_8));
                    throw new IOException("Simulated full disk / interrupted source");
                }
                MissingFileImporter.copyBytes(file, pending);
            };
            MissingFileImporter.Result failed = MissingFileImporter.importMissing(source.toFile(), target.toFile(), relative ->
                    relative.toString().equals("old-name.json") ? null : relative, copier);
            check(!failed.errors().isEmpty(), "failure is reported");
            check(!Files.exists(target.resolve("retry.json")), "failed copy never publishes a partial layout");
            check(read(source.resolve("retry.json")).equals("complete-value"), "failure retains original");
            try (Stream<Path> files = Files.walk(target)) {
                check(files.noneMatch(path -> path.getFileName().toString().endsWith(".part")), "failed copy leaves no pending artifact");
            }
            fail.set(false);
            MissingFileImporter.importMissing(source.toFile(), target.toFile(), relative ->
                    relative.toString().equals("old-name.json") ? null : relative, copier);
            check(read(target.resolve("retry.json")).equals("complete-value"), "later retry completes missing file");
            boolean rejected = false;
            try { MissingFileImporter.importMissing(source.toFile(), source.resolve("nested").toFile(), null, null); }
            catch (IOException expected) { rejected = true; }
            check(rejected, "overlapping trees are rejected");
            check(!Files.exists(source.resolve("nested")), "rejecting overlap does not create directories in the legacy source");
            Files.write(source.resolve("escape.json"), "stay-inside".getBytes(StandardCharsets.UTF_8));
            MissingFileImporter.Result escaped = MissingFileImporter.importMissing(source.toFile(), target.toFile(),
                    relative -> relative.getFileName().toString().equals("escape.json") ? Path.of("../outside.json") : null, null);
            check(!escaped.errors().isEmpty() && !Files.exists(target.getParent().resolve("outside.json")), "mapper cannot escape destination");
            Path outside = Files.createDirectories(temp.resolve("outside"));
            Files.write(outside.resolve("hidden.json"), "outside-secret".getBytes(StandardCharsets.UTF_8));
            boolean symlinks = true;
            try {
                Files.createSymbolicLink(source.resolve("external-dir"), outside);
                Files.createSymbolicLink(source.resolve("external-file.json"), outside.resolve("hidden.json"));
                Files.createSymbolicLink(source.resolve("cycle"), source);
                Files.createDirectories(source.resolve("blocked"));
                Files.write(source.resolve("blocked/hidden.json"), "not-to-write".getBytes(StandardCharsets.UTF_8));
                Files.createSymbolicLink(target.resolve("blocked"), outside);
            } catch (IOException | UnsupportedOperationException | SecurityException unavailable) {
                symlinks = false;
                System.out.println("Symlink fixture unavailable on this host.");
            }
            if (symlinks) {
                MissingFileImporter.importMissing(source.toFile(), target.toFile(), relative -> {
                    String name=relative.getFileName().toString();
                    return name.equals("old-name.json") || name.equals("escape.json") ? null : relative;
                }, null);
                check(!Files.exists(target.resolve("external-dir")), "source directory symlinks are not followed");
                check(!Files.exists(target.resolve("external-file.json")), "source file symlinks are not followed");
                check(!Files.exists(target.resolve("cycle")), "ancestor cycle cannot recurse");
                check(read(outside.resolve("hidden.json")).equals("outside-secret"), "target symlink cannot redirect a write");
                Path linkedProduct = temp.resolve("linked-product");
                Files.createSymbolicLink(linkedProduct, outside);
                rejected = false;
                try { MissingFileImporter.importMissing(source.toFile(), linkedProduct.resolve("control").toFile(), null, null); }
                catch (IOException expected) { rejected = true; }
                check(rejected && !Files.exists(outside.resolve("control")), "product root symlink cannot redirect or create controller storage");
                Path linkedLegacy = temp.resolve("linked-legacy");
                Files.createSymbolicLink(linkedLegacy, source.getParent());
                rejected = false;
                try { MissingFileImporter.importMissing(linkedLegacy.resolve("control").toFile(), target.toFile(), null, null); }
                catch (IOException expected) { rejected = true; }
                check(rejected, "legacy root symlink is not traversed");
            }
        } finally {
            try (Stream<Path> files = Files.walk(temp)) {
                for (Path path : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
        System.out.println("Legacy import regressions passed: " + checks + " checks.");
    }
    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
    private static void check(boolean condition,String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
