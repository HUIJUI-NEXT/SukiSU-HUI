package com.huijui.hcl.core;

import com.huijui.hcl.core.launch.LaunchLifecycle;
import com.huijui.hcl.core.launch.NativeLaunchArguments;
import com.huijui.hcl.core.launch.RuntimeFiles;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/** Host-runnable tests for the native boundary. Does not load an Android or game JVM. */
public final class NativeRuntimeRegressionTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        String[] source = {"-Djava.library.path=old", "-Dcustom=-Djava.library.path=keep", "${gl_lib_name}", "${egl_lib_name}", "--accessToken=private"};
        String[] rebased = NativeLaunchArguments.rebase("/java", source, "/native", "/gl.so", "/egl.so");
        check(rebased[0].equals("/java/bin/java"), "executable is prepended");
        check(rebased[1].equals("-Djava.library.path=/native"), "real library property is rebased");
        check(rebased[2].equals("-Dcustom=-Djava.library.path=keep"), "property substring is not corrupted");
        check(rebased[3].equals("/gl.so") && rebased[4].equals("/egl.so"), "GL placeholders resolve");
        check(source[0].equals("-Djava.library.path=old"), "source arguments are immutable");
        check(rebased[5].equals("--accessToken=private"), "native credentials remain untouched");
        check(NativeLaunchArguments.redactInlineCredential(rebased[5]).equals("--accessToken=***"), "inline credential log redacts");
        check(NativeLaunchArguments.isCredentialOption("--accessToken"), "separate credential value is detectable");
        check(NativeLaunchArguments.isSensitiveEnvironmentKey("MY_API_KEY"), "custom API credentials redact in env logs");
        check(Arrays.equals(NativeLaunchArguments.environmentEntry("KEY=x=y="), new String[]{"KEY", "x=y="}), "environment values retain further equals");
        check(Arrays.equals(NativeLaunchArguments.environmentEntry("KEY="), new String[]{"KEY", ""}), "explicit empty env survives");
        check(NativeLaunchArguments.environmentEntry("DLOPEN") == null, "malformed renderer directive safely ignored");
        check(NativeLaunchArguments.environmentEntry("=value") == null, "empty environment name rejected");
        check(NativeLaunchArguments.environmentEntry("TWO WORDS=value") == null, "invalid environment name rejected");
        boolean rejected = false;
        try { NativeLaunchArguments.rebase("/java", new String[]{"a\0b"}, "/native", "gl", "egl"); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "embedded NUL blocked before native C argument truncation");

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (int pass = 0; pass < 100; pass++) {
                LaunchLifecycle lifecycle = new LaunchLifecycle();
                AtomicInteger starts = new AtomicInteger();
                AtomicInteger exits = new AtomicInteger();
                CountDownLatch gate = new CountDownLatch(1);
                List<Future<?>> work = new ArrayList<>();
                for (int i = 0; i < 32; i++) work.add(pool.submit(() -> {
                    try { gate.await(); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
                    if (lifecycle.tryStart()) starts.incrementAndGet();
                }));
                gate.countDown();
                for (Future<?> future : work) future.get();
                check(starts.get() == 1, "only one JNI launch wins a concurrent start");
                work.clear();
                for (int i = 0; i < 32; i++) work.add(pool.submit(() -> { if (lifecycle.tryExit()) exits.incrementAndGet(); }));
                for (Future<?> future : work) future.get();
                check(exits.get() == 1, "native/Java exit callback delivered once");
                check(lifecycle.isExited() && !lifecycle.tryStart(), "bridge cannot restart after exit");
            }
            LaunchLifecycle earlyExit = new LaunchLifecycle();
            check(earlyExit.tryExit() && !earlyExit.tryStart() && !earlyExit.tryExit(), "setup failure is terminal before JVM starts");
        } finally {
            pool.shutdownNow();
        }

        Path temp = Files.createTempDirectory("hcl-native-regression-");
        try {
            String release = "OS_ARCH=\"aarch64\"\r\nEMPTY=\r\nCONFIG=\"x=y=z\"\nMALFORMED\n# ignored=true\n";
            Files.write(temp.resolve("release"), release.getBytes(StandardCharsets.UTF_8));
            Map<String, String> metadata = RuntimeFiles.readRelease(temp.toFile());
            check(metadata.get("OS_ARCH").equals("aarch64"), "quoted release architecture");
            check(metadata.get("EMPTY").isEmpty(), "empty release values accepted");
            check(metadata.get("CONFIG").equals("x=y=z"), "release value with equals is preserved");
            check(!metadata.containsKey("# ignored"), "release comments ignored");
            rejected = false;
            try { RuntimeFiles.readBounded(temp.resolve("release").toFile(), 4); }
            catch (IOException expected) { rejected = true; }
            check(rejected, "oversize metadata blocked without integer cast or allocation");
            Path nested = Files.createDirectories(temp.resolve("jre/lib"));
            Files.write(nested.resolve("b.so"), new byte[0]);
            Files.write(nested.resolve("a.so"), new byte[0]);
            Files.write(nested.resolve("not-a-library.txt"), new byte[0]);
            boolean symlinks = true;
            try {
                Files.createSymbolicLink(nested.resolve("loop"), temp);
                Files.createSymbolicLink(nested.resolve("alias.so"), nested.resolve("a.so"));
            } catch (IOException | UnsupportedOperationException | SecurityException e) {
                symlinks = false;
                System.out.println("Symlink fixture unavailable on host; non-following walk still compiled and tested on ordinary directories.");
            }
            ArrayList<File> libraries = RuntimeFiles.sharedLibraries(temp.toFile());
            check(libraries.size() == 2, "only native libraries returned and aliases deduplicated");
            check(libraries.get(0).getName().equals("a.so"), "deterministic library ordering");
            if (symlinks) check(libraries.size() == 2, "ancestor symlink cannot recurse forever");
        } finally {
            try (Stream<Path> paths = Files.walk(temp)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
            }
        }
        System.out.println("Native runtime regression passed: " + checks + " checks.");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
