package com.tungsten.fclcore.mod.curse;

import com.tungsten.fclcore.download.BMCLAPIDownloadProvider;
import com.tungsten.fclcore.download.DefaultCacheRepository;
import com.tungsten.fclcore.download.DefaultDependencyManager;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.game.Version;
import com.tungsten.fclcore.mod.Modpack;
import com.tungsten.fclcore.mod.ModpackCompletionException;
import com.tungsten.fclcore.mod.ModpackConfiguration;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.task.TaskEvent;
import com.tungsten.fclcore.task.TaskExecutor;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.FileUtils;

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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/** Exercises the real DefaultGameBuilder failure chain and the enclosing installer's cleanup. */
public class CurseInstallTaskTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void failedGameBuildPreservesAnExistingInstanceAndItsWorlds() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        Files.createDirectories(target.resolve("saves/world"));
        Files.write(target.resolve("saves/world/level.dat"), "existing world".getBytes(StandardCharsets.UTF_8));
        fixture.writeConfig(manifest(List.of()));
        fixture.repository.register("pack");

        CurseInstallTask install = fixture.install();
        fixture.keepOnlyGameBuild(install);
        TaskExecutor executor = install.executor();
        assertFalse(executor.test());
        assertEquals("simulated game download failure", executor.getException().getMessage());
        assertEquals(0, fixture.repository.removals.get());
        assertEquals("existing world", read(target.resolve("saves/world/level.dat")));
        assertTrue(Files.isRegularFile(fixture.repository.getModpackConfiguration("pack").toPath()));
    }

    @Test public void failedNewInstallationCleansOnlyItsClaimedDirectory() throws Exception {
        Fixture fixture = fixture();
        CurseInstallTask install = fixture.install();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        assertFalse(Files.exists(target)); // Constructing a task never reserves the target.
        fixture.keepOnlyGameBuild(install);
        assertFalse(install.executor().test());
        assertEquals(1, fixture.repository.removals.get());
        assertFalse(Files.exists(target));
    }

    @Test public void targetCreatedByAnotherInstallAfterConstructionIsNeverDeleted() throws Exception {
        Fixture fixture = fixture();
        CurseInstallTask install = fixture.install();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        Files.createDirectories(target);
        Files.write(target.resolve("other-install.txt"), "belongs to another install".getBytes(StandardCharsets.UTF_8));
        fixture.keepOnlyGameBuild(install);
        assertFalse(install.executor().test());
        assertEquals(0, fixture.downloads.get());
        assertEquals(0, fixture.repository.removals.get());
        assertEquals("belongs to another install", read(target.resolve("other-install.txt")));
    }

    @Test public void incompleteNewInstallationRemainsAvailableForRetry() throws Exception {
        Fixture fixture = fixture();
        CurseInstallTask install = fixture.install();
        install.preExecute();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        Files.write(target.resolve("manifest.json"), "retry metadata".getBytes(StandardCharsets.UTF_8));
        Field exception = Task.class.getDeclaredField("exception");
        exception.setAccessible(true);
        exception.set(install, new ModpackCompletionException());
        install.onDone().fireEvent(new TaskEvent(this, install, true));
        assertEquals(0, fixture.repository.removals.get());
        assertEquals("retry metadata", read(target.resolve("manifest.json")));
    }

    @Test public void defaultGameBuilderStillCleansItsFailedNewTarget() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("standalone").toPath();
        Files.createDirectories(target);
        Task<?> build = fixture.dependency.gameBuilder().name("standalone").gameVersion("1.20.1").buildAsync();
        assertFalse(build.executor().test());
        assertEquals(1, fixture.repository.removals.get());
        assertFalse(Files.exists(target));
    }

    @Test public void staleManifestCannotDeleteFilesOutsideTheModsDirectoryDuringUpdate() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        Files.createDirectories(target.resolve("mods"));
        Files.write(target.resolve("keep.jar"), "user file".getBytes(StandardCharsets.UTF_8));
        fixture.writeConfig(manifest(List.of(new CurseManifestFile(1, 1001, "../keep.jar", null, true))));
        CurseInstallTask install = fixture.install();
        try { install.execute(); fail("An unsafe stale manifest must not delete user files"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("Invalid CurseForge file name")); }
        assertEquals("user file", read(target.resolve("keep.jar")));
        assertEquals(0, fixture.repository.removals.get());
    }

    @Test public void updateRemovesObsoleteModWhenItsSavedHashStillMatches() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        String oldBytes = "old packaged mod";
        Files.createDirectories(target.resolve("mods"));
        Files.write(target.resolve("mods/old.jar"), oldBytes.getBytes(StandardCharsets.UTF_8));
        fixture.writeConfig(manifest(List.of(manifestFileWithSha1(10, 10010, "old.jar", oldBytes))));

        fixture.install().execute();

        assertFalse(Files.exists(target.resolve("mods/old.jar")));
    }

    @Test public void updatePreservesObsoleteModWhenUserChangedItsContents() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        String oldBytes = "old packaged mod";
        String editedBytes = "user modified this mod";
        Files.createDirectories(target.resolve("mods"));
        Files.write(target.resolve("mods/old.jar"), editedBytes.getBytes(StandardCharsets.UTF_8));
        fixture.writeConfig(manifest(List.of(manifestFileWithSha1(10, 10010, "old.jar", oldBytes))));

        fixture.install().execute();

        assertEquals(editedBytes, read(target.resolve("mods/old.jar")));
    }

    @Test public void updatePreservesObsoleteModWhenOldManifestHasNoSupportedHash() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        String oldBytes = "old mod with unavailable checksum";
        Files.createDirectories(target.resolve("mods"));
        Files.write(target.resolve("mods/old.jar"), oldBytes.getBytes(StandardCharsets.UTF_8));
        fixture.writeConfig(manifest(List.of(new CurseManifestFile(10, 10010, "old.jar", null, true))));

        fixture.install().execute();

        assertEquals(oldBytes, read(target.resolve("mods/old.jar")));
    }

    @Test public void updateDoesNotDeleteMatchingOldModThroughSymlinkedModsDirectory() throws Exception {
        Fixture fixture = fixture();
        Path target = fixture.repository.getVersionRoot("pack").toPath();
        Path outside = temporary.newFolder("external-mods").toPath();
        String oldBytes = "old packaged mod";
        Files.createDirectories(target);
        Files.write(outside.resolve("old.jar"), oldBytes.getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(target.resolve("mods"), outside);
        fixture.writeConfig(manifest(List.of(manifestFileWithSha1(10, 10010, "old.jar", oldBytes))));

        fixture.install().execute();

        assertEquals(oldBytes, read(outside.resolve("old.jar")));
        assertTrue(Files.isSymbolicLink(target.resolve("mods")));
    }

    private static CurseManifestFile manifestFileWithSha1(int projectId, int fileId, String fileName, String contents) throws Exception {
        byte[] bytes = contents.getBytes(StandardCharsets.UTF_8);
        String hash = java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        return new CurseManifestFile(projectId, fileId, fileName, null, true).withHashes(Map.of("sha1", hash));
    }

    private Fixture fixture() throws Exception {
        Path root = temporary.newFolder().toPath();
        TrackingRepository repository = new TrackingRepository(root);
        AtomicInteger downloads = new AtomicInteger();
        DefaultDependencyManager dependency = new DefaultDependencyManager(repository,
                new BMCLAPIDownloadProvider("https://example.invalid"), new DefaultCacheRepository(root.resolve("cache-test"))) {
            @Override public Task<Version> installLibraryAsync(String gameVersion, Version base, String libraryId, String libraryVersion) {
                return Task.supplyAsync(() -> {
                    downloads.incrementAndGet();
                    throw new IOException("simulated game download failure");
                });
            }
        };
        return new Fixture(repository, dependency, downloads);
    }

    private static CurseManifest manifest(List<CurseManifestFile> files) {
        return new CurseManifest(CurseManifest.MINECRAFT_MODPACK, 1, "Test pack", "1.0", "Test", "overrides",
                new CurseManifestMinecraft("1.20.1", List.of()), files);
    }
    private static String read(Path file) throws IOException { return new String(Files.readAllBytes(file), StandardCharsets.UTF_8); }

    private static final class TrackingRepository extends DefaultGameRepository {
        final AtomicInteger removals = new AtomicInteger();
        TrackingRepository(Path root) { super(root.toFile()); versions = new HashMap<>(); }
        void register(String id) { versions.put(id, new Version(id)); }
        @Override public File getRunDirectory(String id) { return getVersionRoot(id); }
        @Override public boolean removeVersionFromDisk(String id) {
            removals.incrementAndGet();
            return FileUtils.deleteDirectoryQuietly(getVersionRoot(id));
        }
    }
    private static final class Fixture {
        final TrackingRepository repository;
        final DefaultDependencyManager dependency;
        final AtomicInteger downloads;
        Fixture(TrackingRepository repository, DefaultDependencyManager dependency, AtomicInteger downloads) {
            this.repository = repository; this.dependency = dependency; this.downloads = downloads;
        }
        CurseInstallTask install() {
            CurseManifest manifest = manifest(List.of());
            Modpack modpack = new Modpack("Test pack", "Test", "1.0", "1.20.1", "Test", StandardCharsets.UTF_8, manifest) {
                @Override public Task<?> getInstallTask(DefaultDependencyManager manager, File zip, String name) {
                    throw new UnsupportedOperationException();
                }
            };
            return new CurseInstallTask(dependency, new File(repository.getBaseDirectory(), "unused.zip"), modpack, manifest, "pack");
        }
        void keepOnlyGameBuild(CurseInstallTask install) {
            // Isolate the first production stage so tests fail in the real builder, before ZIP and completion work.
            Task<?> builder = install.getDependents().iterator().next();
            install.getDependents().clear();
            install.getDependents().add(builder);
            install.getDependencies().clear();
        }
        void writeConfig(CurseManifest old) throws IOException {
            File config = repository.getModpackConfiguration("pack");
            Files.createDirectories(config.toPath().getParent());
            Files.write(config.toPath(), JsonUtils.GSON.toJson(new ModpackConfiguration<>(old, "Curse", "Test", "1.0", List.of())).getBytes(StandardCharsets.UTF_8));
        }
    }
}
