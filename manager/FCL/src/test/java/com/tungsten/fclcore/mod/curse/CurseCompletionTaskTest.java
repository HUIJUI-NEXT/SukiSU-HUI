package com.tungsten.fclcore.mod.curse;

import com.tungsten.fclcore.download.BMCLAPIDownloadProvider;
import com.tungsten.fclcore.download.ComponentVersionList;
import com.tungsten.fclcore.download.DefaultCacheRepository;
import com.tungsten.fclcore.download.DefaultDependencyManager;
import com.tungsten.fclcore.download.DownloadProvider;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.game.GameComponentType;
import com.tungsten.fclcore.mod.ModpackCompletionException;
import com.tungsten.fclcore.mod.RemoteMod;
import com.tungsten.fclcore.task.FileDownloadTask;
import com.tungsten.fclcore.task.Task;
import com.tungsten.fclcore.util.InvocationDispatcher;
import com.tungsten.fclcore.util.function.ExceptionalBiFunction;
import com.tungsten.fclcore.util.function.ExceptionalFunction;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.ChecksumMismatchException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.*;

/** Runs manifest completion and its real file downloads against controlled HTTP responses. */
public class CurseCompletionTaskTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private static final byte[] BODY = "verified CurseForge mod".getBytes(StandardCharsets.UTF_8);

    @Test public void classificationFailureRetainsOtherDownloadsAndCannotReportSuccess() throws Exception {
        IOException unavailable = new IOException("project mirror unavailable");
        Fixture fixture = fixture(null);
        CurseCompletionTask task = fixture.task(manifest(List.of(known(1, "good.jar"), known(2, "missing.jar"))),
                noFileLookup(), id -> { if ("2".equals(id)) throw unavailable; return mod(6); });
        task.execute();
        assertEquals(1, task.getDependencies().size());
        markDependenciesSucceeded(task);
        try {
            task.postExecute();
            fail("An omitted file must fail completion even when the other download succeeded");
        } catch (ModpackCompletionException expected) {
            assertArrayEquals(new Throwable[] { unavailable }, expected.getSuppressed());
        }
    }

    @Test public void missingFileMetadataRetainsDeletedFileReason() throws Exception {
        FileNotFoundException deleted = new FileNotFoundException("deleted file 2/2002");
        Fixture fixture = fixture(null);
        CurseCompletionTask task = fixture.task(manifest(List.of(new CurseManifestFile(2, 2002, null, null, true))),
                (project, file) -> { throw deleted; }, id -> mod(6));
        task.execute();
        assertTrue(task.getDependencies().isEmpty());
        markDependenciesSucceeded(task);
        try {
            task.postExecute();
            fail("Deleted required files cannot produce a complete installation");
        } catch (ModpackCompletionException expected) {
            assertTrue(expected.getCause() instanceof FileNotFoundException);
            assertArrayEquals(new Throwable[] { deleted }, expected.getSuppressed());
        }
    }

    @Test public void modsResourcePacksAndShadersUseTheActualCustomRunDirectory() throws Exception {
        Path custom = temporary.newFolder("custom-run").toPath();
        Fixture fixture = fixture(custom.toFile());
        CurseCompletionTask task = fixture.task(manifest(List.of(known(1, "mod.jar"), known(2, "resource.zip"), known(3, "shader.zip"))),
                noFileLookup(), id -> mod("2".equals(id) ? 12 : "3".equals(id) ? 6552 : 6));
        task.execute();
        List<File> destinations = new ArrayList<>();
        for (Task<?> counted : task.getDependencies()) destinations.add(download(counted).getFile());
        assertTrue(destinations.contains(custom.resolve("mods/mod.jar").toFile()));
        assertTrue(destinations.contains(custom.resolve("resourcepacks/resource.zip").toFile()));
        assertTrue(destinations.contains(custom.resolve("shaderpacks/shader.zip").toFile()));
        assertFalse(destinations.stream().anyMatch(file -> file.toPath().startsWith(fixture.repository.getVersionRoot("pack").toPath())));
    }

    @Test public void mirrorFallbackDownloadsVerifiedBytesAndPersistsHashesForRetry() throws Exception {
        Responses responses = new Responses(BODY);
        Fixture fixture = fixture(null, responses);
        Map<String, String> hashes = Map.of("sha1", hash("SHA-1", BODY), "md5", "0".repeat(32));
        CurseCompletionTask task = fixture.task(manifest(List.of(new CurseManifestFile(1, 1001, null, null, true))),
                (project, file) -> new RemoteMod.File(hashes, "https://edge.forgecdn.net/files/1/1/mod.jar", "mod.jar"), id -> mod(6));
        task.execute();
        FileDownloadTask fetch = download(task.getDependencies().iterator().next());
        muteProgress(fetch);
        fetch.execute();
        assertArrayEquals(BODY, Files.readAllBytes(fetch.getFile().toPath()));
        assertEquals(List.of("official.baidupcs.com", "mirror.baidupcs.com"), responses.hosts);

        Path stored = fixture.repository.getVersionRoot("pack").toPath().resolve("manifest.json");
        CurseManifest retry = JsonUtils.GSON.fromJson(new String(Files.readAllBytes(stored), StandardCharsets.UTF_8), CurseManifest.class);
        assertEquals(hashes, retry.getFiles().get(0).getHashes());
        assertEquals("mod.jar", retry.getFiles().get(0).getFileName());
        assertEquals("https://edge.forgecdn.net/files/1/1/mod.jar", retry.getFiles().get(0).getUrl().toString());
    }

    @Test public void corruptMirrorCannotReplaceAnInstalledMod() throws Exception {
        for (String algorithm : List.of("SHA-1", "MD5")) assertCorruptMirrorPreservesFile(algorithm);
    }

    private void assertCorruptMirrorPreservesFile(String algorithm) throws Exception {
        Responses responses = new Responses("wrong bytes".getBytes(StandardCharsets.UTF_8));
        Fixture fixture = fixture(null, responses);
        CurseManifestFile file = known(1, "mod.jar").withHashes(Map.of("SHA-1".equals(algorithm) ? "sha1" : "md5", hash(algorithm, BODY)));
        CurseCompletionTask task = fixture.task(manifest(List.of(file)), noFileLookup(), id -> mod(6));
        task.execute();
        FileDownloadTask fetch = download(task.getDependencies().iterator().next());
        Files.createDirectories(fetch.getFile().toPath().getParent());
        byte[] old = "preserved installed mod".getBytes(StandardCharsets.UTF_8);
        Files.write(fetch.getFile().toPath(), old); // Existing destination appears after completion planned the download.
        muteProgress(fetch);
        try {
            fetch.execute();
            fail("The supplied manifest " + algorithm + " must reject corrupt mirror data");
        } catch (IOException expected) {
            Throwable root = expected;
            while (root.getCause() != null) root = root.getCause();
            assertTrue(root instanceof ChecksumMismatchException);
            assertEquals(algorithm, ((ChecksumMismatchException) root).getAlgorithm());
        }
        assertArrayEquals(old, Files.readAllBytes(fetch.getFile().toPath()));
    }

    @Test public void manifestWithoutHashesRemainsReadableAndCopiesPreserveHashes() {
        CurseManifestFile legacy = JsonUtils.GSON.fromJson("{\"projectID\":1,\"fileID\":1001,\"required\":true}", CurseManifestFile.class);
        assertTrue(legacy.getHashes().isEmpty());
        Map<String, String> hashes = Map.of("sha1", "a".repeat(40));
        CurseManifestFile filled = legacy.withHashes(hashes).withFileName("mod.jar").withURL("https://example.org/mod.jar");
        assertEquals(hashes, filled.getHashes());
        assertTrue(legacy.getHashes().isEmpty());
        try { filled.getHashes().put("md5", "bad"); fail("Hash extension must be immutable"); }
        catch (UnsupportedOperationException expected) { }
    }

    @Test public void apiHashesSurviveConversionIncludingMd5OnlyFiles() {
        CurseAddon.LatestFile both = latest(List.of(new CurseAddon.LatestFileHash("a".repeat(40), 1),
                new CurseAddon.LatestFileHash("b".repeat(32), 2), new CurseAddon.LatestFileHash("ignored", 3)));
        assertEquals(Map.of("sha1", "a".repeat(40), "md5", "b".repeat(32)), both.toVersion().file().hashes());
        RemoteMod.File md5 = latest(List.of(new CurseAddon.LatestFileHash("b".repeat(32), 2))).toVersion().file();
        assertEquals("MD5", md5.getIntegrityCheck().getAlgorithm());
        assertEquals("b".repeat(32), md5.getIntegrityCheck().getChecksum());
    }

    @Test public void generatedCdnUrlsUseAsciiDigitsUnderArabicLocale() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"));
            assertEquals("https://edge.forgecdn.net/files/1234/567/mod.jar", latest(List.of()).downloadUrl());
            assertEquals("https://edge.forgecdn.net/files/1234/567/mod.jar", new CurseManifestFile(1, 1234567, "mod.jar", null, true).getUrl().toString());
        } finally { Locale.setDefault(original); }
    }

    @Test public void manifestFileNamesCannotEscapeAnyResourceDirectory() throws Exception {
        List<String> invalid = List.of("../escape.jar", "..\\escape.jar", "/absolute.jar", "C:\\absolute.jar",
                "C:/absolute.jar", "C:relative.jar", "\\\\server\\share\\file.jar", ".", "..", "nested/mod.jar", "nul\0.jar");
        for (int classId : List.of(6, 12, 6552)) {
            for (String name : invalid) {
                Fixture fixture = fixture(null);
                Path outside = fixture.repository.getBaseDirectory().toPath().resolve("escape.jar");
                Files.write(outside, BODY);
                CurseManifestFile file = new CurseManifestFile(1, 1001, name, "https://example.org/mod.jar", true);
                CurseCompletionTask task = fixture.task(manifest(List.of(file)), noFileLookup(), id -> mod(classId));
                task.execute();
                assertTrue("Unsafe file name scheduled: " + name, task.getDependencies().isEmpty());
                assertArrayEquals(BODY, Files.readAllBytes(outside));
                markDependenciesSucceeded(task);
                try { task.postExecute(); fail("Unsafe manifest file must fail completion: " + name); }
                catch (ModpackCompletionException expected) {
                    assertTrue(expected.getSuppressed()[0].getMessage().contains("Invalid CurseForge file name"));
                }
            }
        }
    }

    @Test public void apiFileNamesAreCheckedBeforeTheyArePersistedOrDownloaded() throws Exception {
        Fixture fixture = fixture(null);
        CurseCompletionTask task = fixture.task(manifest(List.of(new CurseManifestFile(1, 1001, null, null, true))),
                (project, file) -> new RemoteMod.File(Map.of(), "https://example.org/mod.jar", "../api-escape.jar"), id -> mod(6));
        task.execute();
        assertTrue(task.getDependencies().isEmpty());
        String stored = new String(Files.readAllBytes(fixture.repository.getVersionRoot("pack").toPath().resolve("manifest.json")), StandardCharsets.UTF_8);
        assertFalse(stored.contains("api-escape.jar"));
        markDependenciesSucceeded(task);
        try { task.postExecute(); fail("Unsafe API file must fail completion"); }
        catch (ModpackCompletionException expected) {
            assertTrue(expected.getSuppressed()[0].getMessage().contains("Invalid CurseForge file name"));
        }
    }

    @Test public void singleUnicodeFileNamesRemainSupported() throws Exception {
        String name = "中文模组-🦊.jar";
        Fixture fixture = fixture(null);
        CurseCompletionTask task = fixture.task(manifest(List.of(known(1, name))), noFileLookup(), id -> mod(6));
        task.execute();
        assertEquals(fixture.repository.getBaseDirectory().toPath().resolve("mods").resolve(name).toFile(),
                download(task.getDependencies().iterator().next()).getFile());
    }

    private Fixture fixture(File run) throws Exception { return fixture(run, null); }
    private Fixture fixture(File run, Responses responses) throws Exception {
        Path root = temporary.newFolder().toPath();
        DefaultGameRepository repository = new DefaultGameRepository(root.toFile()) {
            @Override public File getRunDirectory(String id) { return run == null ? getBaseDirectory() : run; }
        };
        Files.createDirectories(repository.getVersionRoot("pack").toPath());
        BMCLAPIDownloadProvider fallback = new BMCLAPIDownloadProvider("https://example.invalid");
        DownloadProvider provider = new DownloadProvider() {
            @Override public List<URL> getVersionListURLs() { return fallback.getVersionListURLs(); }
            @Override public List<URL> getAssetObjectCandidates(String location) { return fallback.getAssetObjectCandidates(location); }
            @Override public String injectURL(String url) { return fallback.injectURL(url); }
            @Override public ComponentVersionList<?> getVersionList(GameComponentType type) { return fallback.getVersionList(type); }
            @Override public int getConcurrency() { return 1; }
            @Override public List<URL> injectURLWithCandidates(String url) {
                if (responses == null) return fallback.injectURLWithCandidates(url);
                try { return List.of(responses.url("official"), responses.url("mirror")); }
                catch (IOException e) { throw new AssertionError(e); }
            }
        };
        DefaultDependencyManager dependency = new DefaultDependencyManager(repository, provider, new DefaultCacheRepository(root.resolve("test-cache")));
        return new Fixture(repository, dependency);
    }

    private static CurseManifest manifest(List<CurseManifestFile> files) {
        return new CurseManifest(CurseManifest.MINECRAFT_MODPACK, 1, "Test pack", "1.0", "Test", "overrides", new CurseManifestMinecraft("1.20.1", List.of()), files);
    }
    private static CurseManifestFile known(int project, String name) {
        return new CurseManifestFile(project, project * 1000 + 1, name, "https://edge.forgecdn.net/files/1/1/" + name, true);
    }
    private static ExceptionalBiFunction<String, String, RemoteMod.File, IOException> noFileLookup() {
        return (project, file) -> { throw new AssertionError("Known manifest files must not be queried again"); };
    }
    private static RemoteMod mod(int classId) {
        CurseAddon addon = new CurseAddon(1, 432, "Test", "test", new CurseAddon.Links("https://example.org", null, null, null),
                "", 4, 1, false, classId, List.of(), classId, List.of(), null, 1, List.of(), List.of(),
                Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, true, 0, true, 0, List.of());
        return addon.toMod();
    }
    private static CurseAddon.LatestFile latest(List<CurseAddon.LatestFileHash> hashes) {
        return new CurseAddon.LatestFile(1234567, 432, 1, true, "Test", "mod.jar", 1, 4, hashes,
                Instant.EPOCH, BODY.length, 1, null, List.of("1.20.1"), List.of(), 0, false, 1L);
    }
    private static String hash(String algorithm, byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
    }
    private static FileDownloadTask download(Task<?> counted) { return (FileDownloadTask) counted.getDependents().iterator().next(); }
    private static void muteProgress(Task<?> task) throws Exception {
        // Replace only this task's UI dispatcher; no Android globals or other tests are modified.
        Field field = Task.class.getDeclaredField("progressUpdate");
        field.setAccessible(true);
        field.set(task, InvocationDispatcher.<Double>runOn(Runnable::run, ignored -> { }));
    }
    private static void markDependenciesSucceeded(Task<?> task) throws Exception {
        Field field = Task.class.getDeclaredField("dependenciesSucceeded");
        field.setAccessible(true);
        field.setBoolean(task, true);
    }

    private static final class Fixture {
        final DefaultGameRepository repository;
        final DefaultDependencyManager dependency;
        Fixture(DefaultGameRepository repository, DefaultDependencyManager dependency) { this.repository = repository; this.dependency = dependency; }
        CurseCompletionTask task(CurseManifest manifest,
                                 ExceptionalBiFunction<String, String, RemoteMod.File, IOException> files,
                                 ExceptionalFunction<String, RemoteMod, IOException> mods) throws Exception {
            CurseCompletionTask task = new CurseCompletionTask(dependency, "pack", manifest, files, mods);
            muteProgress(task);
            return task;
        }
    }
    private static final class Responses extends URLStreamHandler {
        final byte[] body;
        final List<String> hosts = Collections.synchronizedList(new ArrayList<>());
        Responses(byte[] body) { this.body = body; }
        URL url(String label) throws IOException { return new URL(null, "http://" + label + ".baidupcs.com/mod.jar", this); }
        @Override protected URLConnection openConnection(URL url) {
            hosts.add(url.getHost());
            return new HttpURLConnection(url) {
                @Override public int getResponseCode() { return url.getHost().startsWith("official") ? HTTP_NOT_FOUND : HTTP_OK; }
                @Override public long getContentLengthLong() { return body.length; }
                @Override public InputStream getInputStream() { return new ByteArrayInputStream(body); }
                @Override public Map<String, List<String>> getHeaderFields() { return Collections.emptyMap(); }
                @Override public String getHeaderField(String name) { return null; }
                @Override public void disconnect() { }
                @Override public boolean usingProxy() { return false; }
                @Override public void connect() { }
            };
        }
    }
}
