package com.tungsten.fcl.game;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tungsten.fcl.setting.VersionSetting;
import com.tungsten.fclcore.game.DefaultGameRepository;
import com.tungsten.fclcore.game.Version;
import com.tungsten.fclcore.util.gson.JsonUtils;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipFile;

/** Exercises real duplication, effective settings, cloning, persistence and file copies without Android services. */
public class FCLGameRepositoryDuplicationTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void sharedGlobalSourceCreatesAnIsolatedCopyAndPreservesBothWorlds() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.write("options.txt", "shared options");
            fixture.write("saves/world/level.dat", "source world");
            fixture.set(fixture.global, "setJavaArgs", String.class, "-Dkeep=global");

            fixture.duplicate(true);

            fixture.assertIsolatedCopy();
            assertEquals("shared options", fixture.read("versions/copy/options.txt"));
            assertEquals("source world", fixture.read("versions/copy/saves/world/level.dat"));
            assertEquals("source world", fixture.read("saves/world/level.dat"));
            assertEquals("-Dkeep=global", fixture.saved().get("javaArgs").getAsString());
            assertEquals(fixture.root.toFile(), fixture.runDirectory("source"));
            assertFalse((boolean) fixture.setting.getMethod("isIsolateGameDir").invoke(fixture.global));
            Object copied = fixture.repository.getClass().getMethod("getLocalVersionSetting", String.class)
                    .invoke(fixture.repository, "copy");
            fixture.set(copied, "setJavaArgs", String.class, "-Dkeep=copy-only");
            assertEquals("-Dkeep=copy-only", fixture.saved().get("javaArgs").getAsString());
            assertEquals("-Dkeep=global", fixture.setting.getMethod("getJavaArgs").invoke(fixture.global));
        }
    }

    @Test public void copyingASettingsFileThatFollowsGlobalDoesNotKeepTheNewVersionGlobal() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.write("options.txt", "shared options");
            fixture.write("saves/world/level.dat", "source world");
            fixture.localSetting(); // The persisted local file deliberately still follows global settings.

            fixture.duplicate(false);

            fixture.assertIsolatedCopy();
            assertFalse(Files.exists(fixture.root.resolve("versions/copy/saves")));
            assertEquals("source world", fixture.read("saves/world/level.dat"));
            assertEquals("shared options", fixture.read("versions/copy/options.txt"));
            assertTrue(fixture.sourceSaved().get("usesGlobal").getAsBoolean());
        }
    }

    @Test public void forcedModpackIsolationCannotOverwriteTheCopiedEffectiveSettings() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.write("options.txt", "unrelated shared options");
            fixture.write("versions/source/options.txt", "modpack options");
            File marker = (File) fixture.repository.getClass().getMethod("getModpackConfiguration", String.class)
                    .invoke(fixture.repository, "source");
            Files.write(marker.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
            fixture.localSetting();
            fixture.set(fixture.global, "setJavaArgs", String.class, "-Dkeep=modpack-global");
            assertEquals("Fixture source must use forced modpack isolation", fixture.root.resolve("versions/source").toFile(), fixture.runDirectory("source"));

            fixture.duplicate(true);

            fixture.assertIsolatedCopy();
            assertEquals("modpack options", fixture.read("versions/copy/options.txt"));
            assertEquals("unrelated shared options", fixture.read("options.txt"));
            assertEquals("-Dkeep=modpack-global", fixture.saved().get("javaArgs").getAsString());
        }
    }

    @Test public void failureToPersistIsolationIsReportedInsteadOfClaimingACopySucceeded() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.write("options.txt", "shared options");
            fixture.write("versions/source/fclversion.cfg/keep", "existing directory content");
            try {
                fixture.duplicate(true);
                fail("A copy without durable isolation settings must not succeed");
            } catch (InvocationTargetException failed) {
                assertTrue("Storage failure reaches the caller", failed.getCause() instanceof IOException);
            }
            assertEquals("shared options", fixture.read("options.txt"));
            assertEquals("existing directory content", fixture.read("versions/source/fclversion.cfg/keep"));
            assertFalse("Only this failed attempt's newly created destination is removed", Files.exists(fixture.root.resolve("versions/copy")));
        }
    }

    @Test public void anExistingDestinationIsNeverOwnedOrRemovedByTheFailedAttempt() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.write("versions/copy/saves/precious/level.dat", "existing world");
            try {
                fixture.duplicate(true);
                fail("Existing destination must reject duplication");
            } catch (InvocationTargetException failed) {
                assertTrue(failed.getCause() instanceof java.nio.file.FileAlreadyExistsException);
            }
            assertEquals("existing world", fixture.read("versions/copy/saves/precious/level.dat"));
            assertTrue(Files.isRegularFile(fixture.root.resolve("versions/source/source.json")));
            assertFalse(Files.exists(fixture.root.resolve("versions/copy/copy.json")));
        }
    }

    @Test public void aSelfReferencingJarUsesTheCopiedJarEvenAfterTheOriginalIsRemoved() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.sourceJar("source");
            fixture.write("versions/source/source.jar", "standalone game jar");

            fixture.duplicate(false);

            Version copied = JsonUtils.GSON.fromJson(fixture.read("versions/copy/copy.json"), Version.class);
            assertNull("Self alias must become the new version's default jar", copied.getJar());
            File jar = ((DefaultGameRepository) fixture.repository).getVersionJar(copied);
            assertEquals(fixture.root.resolve("versions/copy/copy.jar").toFile(), jar);
            Files.delete(fixture.root.resolve("versions/source/source.jar"));
            assertTrue("Removing the original jar cannot break the copy", jar.isFile());
            assertEquals("standalone game jar", new String(Files.readAllBytes(jar.toPath()), StandardCharsets.UTF_8));
        }
    }

    @Test public void anExternalJarAliasRemainsAnExternalDependency() throws Exception {
        try (Fixture fixture = fixture()) {
            fixture.sourceJar("external");
            fixture.write("versions/external/external.jar", "external game jar");

            fixture.duplicate(false);

            Version copied = JsonUtils.GSON.fromJson(fixture.read("versions/copy/copy.json"), Version.class);
            assertEquals("external", copied.getJar());
            assertEquals(fixture.root.resolve("versions/external/external.jar").toFile(),
                    ((DefaultGameRepository) fixture.repository).getVersionJar(copied));
        }
    }

    private Fixture fixture() throws Exception {
        return new Fixture(temporary.newFolder().toPath());
    }

    private static final class Fixture implements AutoCloseable {
        final Path root;
        final URLClassLoader loader;
        final Class<?> setting;
        final Object global;
        final Object repository;

        Fixture(Path workspace) throws Exception {
            root = Files.createDirectories(workspace.resolve("game"));
            Path isolated = Files.createDirectories(workspace.resolve("isolated"));
            // Only Android-dependent environment seams are replaced, in a private classloader.
            // The repository and complete Kotlin model/serializer are the actual compiled production classes.
            copyProductionFamily(FCLGameRepository.class, isolated);
            copyProductionFamily(VersionSetting.class, isolated);
            List<String> sources = List.of(
                    writeSource(isolated, "com.tungsten.fcl.FCLApp", "public static android.content.Context getAppContext() { return null; }"),
                    writeSource(isolated, "com.tungsten.fclcore.util.platform.MemoryUtils", "public static int findBestRAMAllocation(android.content.Context ignored) { return 1024; }"),
                    writeSource(isolated, "com.tungsten.fcl.setting.Profile", "private final VersionSetting global; public Profile(VersionSetting value) { global=value; } public VersionSetting getGlobalVersionSetting() { return global; }"),
                    writeSource(isolated, "com.mio.JavaManager", "public static java.util.List getJavaList() { return java.util.Collections.emptyList(); }"));
            String classpath = isolated + File.pathSeparator + location(android.content.Context.class)
                    + File.pathSeparator + location(Gson.class) + File.pathSeparator + location(kotlin.Unit.class);
            Object compiler = Class.forName("javax.tools.ToolProvider").getMethod("getSystemJavaCompiler").invoke(null);
            assertNotNull("JDK compiler for isolated Android environment fixtures", compiler);
            String[] compilerArguments = {"--release", "17", "-proc:none", "-classpath", classpath, "-d", isolated.toString(),
                    sources.get(0), sources.get(1), sources.get(2), sources.get(3)};
            assertEquals("Compile environment fixtures", 0, Class.forName("javax.tools.Tool")
                    .getMethod("run", InputStream.class, OutputStream.class, OutputStream.class, String[].class)
                    .invoke(compiler, null, null, null, compilerArguments));
            loader = new URLClassLoader(new URL[] {isolated.toUri().toURL()}, getClass().getClassLoader()) {
                @Override protected synchronized Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    if (name.equals("com.tungsten.fcl.game.FCLGameRepository")
                            || name.startsWith("com.tungsten.fcl.game.FCLGameRepository$")
                            || name.startsWith("com.tungsten.fcl.setting.VersionSetting")
                            || name.equals("com.tungsten.fcl.setting.Profile")
                            || name.equals("com.tungsten.fcl.FCLApp")
                            || name.equals("com.mio.JavaManager")
                            || name.equals("com.tungsten.fclcore.util.platform.MemoryUtils")) {
                        Class<?> loaded = findLoadedClass(name);
                        if (loaded == null) loaded = findClass(name);
                        if (resolve) resolveClass(loaded);
                        return loaded;
                    }
                    return super.loadClass(name, resolve);
                }
            };
            setting = loader.loadClass("com.tungsten.fcl.setting.VersionSetting");
            global = setting.getConstructor().newInstance();
            set(global, "setIsolateGameDir", boolean.class, false);
            Class<?> profile = loader.loadClass("com.tungsten.fcl.setting.Profile");
            Object owner = profile.getConstructor(setting).newInstance(global);
            repository = loader.loadClass("com.tungsten.fcl.game.FCLGameRepository")
                    .getConstructor(profile, File.class).newInstance(owner, root.toFile());
            Field versions = DefaultGameRepository.class.getDeclaredField("versions");
            versions.setAccessible(true);
            versions.set(repository, new TreeMap<>(Map.of("source", new Version("source"))));
            write("versions/source/source.json", "{\"id\":\"source\"}");
        }

        Object localSetting() throws Exception {
            Object local = repository.getClass().getMethod("createLocalVersionSetting", String.class).invoke(repository, "source");
            repository.getClass().getMethod("saveVersionSetting", String.class).invoke(repository, "source");
            return local;
        }

        void duplicate(boolean copySaves) throws Exception {
            repository.getClass().getMethod("duplicateVersion", String.class, String.class, boolean.class)
                    .invoke(repository, "source", "copy", copySaves);
        }

        @SuppressWarnings("unchecked")
        void sourceJar(String jar) throws Exception {
            Field versions = DefaultGameRepository.class.getDeclaredField("versions");
            versions.setAccessible(true);
            Version source = new Version("source").setJar(jar);
            ((Map<String, Version>) versions.get(repository)).put("source", source);
            write("versions/source/source.json", JsonUtils.GSON.toJson(source));
        }

        File runDirectory(String id) throws Exception {
            return (File) repository.getClass().getMethod("getRunDirectory", String.class).invoke(repository, id);
        }

        void assertIsolatedCopy() throws Exception {
            assertEquals(root.resolve("versions/copy").toFile(), runDirectory("copy"));
            assertFalse(saved().get("usesGlobal").getAsBoolean());
            assertTrue(saved().get("isolateGameDir").getAsBoolean());
            Object persisted = new Gson().fromJson(read("versions/copy/fclversion.cfg"), setting);
            assertFalse((boolean) setting.getMethod("isUsesGlobal").invoke(persisted));
            assertTrue((boolean) setting.getMethod("isIsolateGameDir").invoke(persisted));
        }

        JsonObject saved() throws Exception { return JsonParser.parseString(read("versions/copy/fclversion.cfg")).getAsJsonObject(); }
        JsonObject sourceSaved() throws Exception { return JsonParser.parseString(read("versions/source/fclversion.cfg")).getAsJsonObject(); }
        String read(String path) throws Exception { return new String(Files.readAllBytes(root.resolve(path)), StandardCharsets.UTF_8); }
        void write(String path, String value) throws Exception {
            Files.createDirectories(root.resolve(path).getParent());
            Files.write(root.resolve(path), value.getBytes(StandardCharsets.UTF_8));
        }
        void set(Object target, String method, Class<?> type, Object value) throws Exception { setting.getMethod(method, type).invoke(target, value); }
        @Override public void close() throws Exception { loader.close(); }
    }

    private static String writeSource(Path root, String name, String body) throws Exception {
        int dot = name.lastIndexOf('.');
        Path file = root.resolve(name.replace('.', '/') + ".java");
        Files.createDirectories(file.getParent());
        Files.write(file, ("package " + name.substring(0, dot) + "; public class " + name.substring(dot + 1) + " {" + body + "}").getBytes(StandardCharsets.UTF_8));
        return file.toString();
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }

    private static void copyProductionFamily(Class<?> type, Path destination) throws Exception {
        Path source = Path.of(location(type));
        String prefix = type.getName().replace('.', '/');
        if (Files.isDirectory(source)) {
            Path folder = source.resolve(prefix).getParent();
            String simple = type.getSimpleName();
            try (var files = Files.list(folder)) {
                for (Path file : files.filter(path -> path.getFileName().toString().equals(simple + ".class")
                        || path.getFileName().toString().startsWith(simple + "$"))
                        .filter(path -> path.toString().endsWith(".class")).toList()) {
                    Path target = destination.resolve(source.relativize(file));
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target);
                }
            }
        } else {
            try (ZipFile jar = new ZipFile(source.toFile())) {
                for (var entry : jar.stream().filter(item -> item.getName().equals(prefix + ".class")
                        || item.getName().startsWith(prefix + "$"))
                        .filter(item -> item.getName().endsWith(".class")).toList()) {
                    Path target = destination.resolve(entry.getName());
                    Files.createDirectories(target.getParent());
                    try (InputStream bytes = jar.getInputStream(entry)) { Files.copy(bytes, target); }
                }
            }
        }
    }
}
