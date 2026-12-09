package com.tungsten.fclcore.mod;

import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.InvocationDispatcher;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** Actual ZIP extraction and update policy, including preservation of user edits. */
public class ModpackInstallTaskTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private static final String OLD = "original pack config";
    private static final String EDITED = "user custom config";
    private static final String NEW = "updated pack config";

    @Test public void firstInstallationExtractsNestedOverrides() throws Exception {
        Path destination = temporary.getRoot().toPath().resolve("new-instance");
        install(destination, Map.of("config/example.txt", NEW, "mods/中文.jar", "mod bytes"), null);
        assertEquals(NEW, read(destination.resolve("config/example.txt")));
        assertEquals("mod bytes", read(destination.resolve("mods/中文.jar")));
    }

    @Test public void updateRetainsUserEditsWhenTheNewPackKeepsOriginalContents() throws Exception {
        Path destination = destination();
        write(destination.resolve("config/example.txt"), EDITED);
        install(destination, Map.of("config/example.txt", OLD), configuration("config/example.txt", OLD));
        assertEquals(EDITED, read(destination.resolve("config/example.txt")));
    }

    @Test public void updateDoesNotRestoreAFileDeletedByTheUser() throws Exception {
        Path destination = destination();
        install(destination, Map.of("config/example.txt", OLD), configuration("config/example.txt", OLD));
        assertFalse(Files.exists(destination.resolve("config/example.txt")));
    }

    @Test public void updateUpgradesAnUnmodifiedInstalledFile() throws Exception {
        Path destination = destination();
        write(destination.resolve("config/example.txt"), OLD);
        install(destination, Map.of("config/example.txt", NEW), configuration("config/example.txt", OLD));
        assertEquals(NEW, read(destination.resolve("config/example.txt")));
    }

    @Test public void updateRemovesAnObsoleteUnmodifiedFile() throws Exception {
        Path destination = destination();
        write(destination.resolve("config/obsolete.txt"), OLD);
        install(destination, Map.of("config/new.txt", NEW), configuration("config/obsolete.txt", OLD));
        assertFalse(Files.exists(destination.resolve("config/obsolete.txt")));
        assertEquals(NEW, read(destination.resolve("config/new.txt")));
    }

    @Test public void updateRetainsUserEditsToAnObsoleteFile() throws Exception {
        Path destination = destination();
        write(destination.resolve("config/obsolete.txt"), EDITED);
        install(destination, Map.of("config/new.txt", NEW), configuration("config/obsolete.txt", OLD));
        assertEquals(EDITED, read(destination.resolve("config/obsolete.txt")));
        assertEquals(NEW, read(destination.resolve("config/new.txt")));
    }

    @Test public void unsafeStoredPathsFailBeforeAnyExtractionOrDeletion() throws Exception {
        Path destination = destination();
        Path outside = destination.getParent().resolve("outside.txt");
        write(outside, OLD);
        for (String path : List.of("../outside.txt", "config/../../outside.txt", "./outside.txt",
                "/outside.txt", "C:/outside.txt", "..\\outside.txt", "config\\outside.txt",
                "config//outside.txt", "config/", ".", "..", "", "bad\0path")) {
            ModpackConfiguration<Void> configuration = new ModpackConfiguration<>(null, "Test", "Test", "1", List.of(
                    file("config/obsolete.txt", OLD), file(path, OLD)));
            write(destination.resolve("config/obsolete.txt"), OLD);
            try {
                install(destination, Map.of("config/new.txt", NEW), configuration);
                fail("Unsafe override path must fail: " + path);
            } catch (IOException expected) {
                assertTrue(expected.getMessage(), expected.getMessage().contains("Invalid modpack override path"));
            }
            assertEquals(OLD, read(outside));
            assertEquals(OLD, read(destination.resolve("config/obsolete.txt")));
            assertFalse("Validation must precede extraction", Files.exists(destination.resolve("config/new.txt")));
        }
    }

    @Test public void updateCannotWriteThroughAnExistingConfigDirectorySymlink() throws Exception {
        Path destination = destination();
        Path outside = temporary.newFolder("outside-link-target").toPath();
        Path victim = outside.resolve("example.txt");
        write(victim, EDITED);
        Files.createSymbolicLink(destination.resolve("config"), outside);
        ModpackConfiguration<Void> old = new ModpackConfiguration<>(null, "Test", "Test", "1", List.of());
        try {
            install(destination, Map.of("config/example.txt", NEW), old);
            fail("A ZIP update must reject an existing symlink below the destination");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("symbolic link"));
        }
        assertEquals(EDITED, read(victim));
    }

    @Test public void updateCannotReplaceAnExistingConfigFileSymlink() throws Exception {
        Path destination = destination();
        Path outside = temporary.newFolder("outside-file-link-target").toPath().resolve("victim.txt");
        write(outside, EDITED);
        Files.createDirectories(destination.resolve("config"));
        Files.createSymbolicLink(destination.resolve("config/example.txt"), outside);
        ModpackConfiguration<Void> old = new ModpackConfiguration<>(null, "Test", "Test", "1", List.of());
        try {
            install(destination, Map.of("config/example.txt", NEW), old);
            fail("A ZIP update must reject an existing symlink file");
        } catch (IOException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("symbolic link"));
        }
        assertEquals(EDITED, read(outside));
        assertTrue(Files.isSymbolicLink(destination.resolve("config/example.txt")));
    }

    @Test public void installRejectsZipSlipEntries() throws Exception {
        Path destination = destination();
        Path outside = destination.getParent().resolve("outside.txt");
        write(outside, EDITED);
        try {
            install(destination, Map.of("../outside.txt", NEW), null);
            fail("An archive entry must not escape the instance directory");
        } catch (IOException expected) { /* The ZIP provider or extractor rejects traversal. */ }
        assertEquals(EDITED, read(outside));
    }

    private Path destination() throws IOException { return temporary.newFolder().toPath(); }

    private void install(Path destination, Map<String, String> contents, ModpackConfiguration<Void> old) throws Exception {
        File archive = temporary.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
            zip.putNextEntry(new ZipEntry("overrides/"));
            zip.closeEntry();
            for (Map.Entry<String, String> entry : contents.entrySet()) {
                zip.putNextEntry(new ZipEntry("overrides/" + entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        ModpackInstallTask<Void> task = new ModpackInstallTask<>(archive, destination.toFile(),
                StandardCharsets.UTF_8, List.of("overrides"), ignored -> true, old);
        // Dispatch only this task's progress synchronously; no Android globals are replaced.
        Field progress = Task.class.getDeclaredField("progressUpdate");
        progress.setAccessible(true);
        progress.set(task, InvocationDispatcher.<Double>runOn(Runnable::run, ignored -> { }));
        Field message = Task.class.getDeclaredField("messageUpdate");
        message.setAccessible(true);
        message.set(task, InvocationDispatcher.<String>runOn(Runnable::run, ignored -> { }));
        task.execute();
    }

    private static ModpackConfiguration<Void> configuration(String path, String contents) throws Exception {
        return new ModpackConfiguration<>(null, "Test", "Test", "1", List.of(file(path, contents)));
    }

    private static ModpackConfiguration.FileInformation file(String path, String contents) throws Exception {
        String hash = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1")
                .digest(contents.getBytes(StandardCharsets.UTF_8)));
        return new ModpackConfiguration.FileInformation(path, hash);
    }

    private static void write(Path file, String contents) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, contents.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
