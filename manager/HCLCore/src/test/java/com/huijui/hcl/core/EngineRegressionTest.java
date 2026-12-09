package com.huijui.hcl.core;

import com.huijui.hcl.core.launch.HeapArguments;
import com.huijui.hcl.core.launch.LaunchPreflight;
import com.huijui.hcl.core.launch.LaunchTrace;
import com.huijui.hcl.core.launch.LaunchCoordinator;
import com.huijui.hcl.core.launch.MemoryBudget;
import com.huijui.hcl.core.storage.LauncherStorage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

/** Dependency-free suite: runnable with javac/java, including on an offline build machine. */
public final class EngineRegressionTest {
    private static int checks;

    public static void main(String[] args) throws Exception {
        LaunchCoordinator.Lease first = LaunchCoordinator.tryAcquire();
        check(first != null && LaunchCoordinator.tryAcquire() == null, "parallel launch preparation is refused");
        first.close();
        LaunchCoordinator.Lease next = LaunchCoordinator.tryAcquire();
        check(next != null, "completed launch releases preparation gate");
        first.close();
        check(LaunchCoordinator.tryAcquire() == null, "old completion cannot release a newer session");
        next.close();
        MemoryBudget.Decision pressure = MemoryBudget.calculate(4096, 768, 4096, true, false);
        check(pressure.heapMiB <= 256, "low memory cannot allocate a configured 4 GiB minimum");
        check(pressure.lowMemory, "pressure is observable");
        check(pressure.initialHeapMiB <= pressure.heapMiB, "initial heap fits");
        check(MemoryBudget.calculate(16384, 12000, 512, true, true).heapMiB <= 1024, "32-bit cap");
        check(MemoryBudget.calculate(16384, 12000, 768, false, false).heapMiB == 768, "manual selection retained when safe");
        check(MemoryBudget.calculate(4096, 0, 8192, true, false).heapMiB == 64, "exhausted memory has no unsafe minimum");
        for (int total : new int[] {1024, 2048, 4096, 8192, 16384}) {
            for (int available = 0; available <= total; available += 128) {
                MemoryBudget.Decision budget = MemoryBudget.calculate(total, available, 4096, true, false);
                check(budget.heapMiB <= Math.max(64, available), "heap cannot exceed available RAM");
                check(budget.heapMiB <= budget.safetyLimitMiB, "budget obeys ceiling");
            }
        }
        HeapArguments.Resolution explicit = HeapArguments.resolve(Arrays.asList("-Xmx128m", "-Dexample=true"), 2048, 512);
        check(explicit.generatedMaxMiB == null && explicit.generatedMinMiB == 128, "explicit small Xmx caps generated Xms");
        check(explicit.effectiveMaxBytes == 128 * 1048576L, "effective max is actual max");
        HeapArguments.Resolution xx = HeapArguments.resolve(Arrays.asList("-XX:MaxHeapSize=2G", "-XX:InitialHeapSize=512m"), 4096, 256);
        check(xx.generatedMaxMiB == null && xx.generatedMinMiB == null, "XX heap aliases suppress defaults");
        check(HeapArguments.resolve(Collections.singletonList("-Xms0"), 2048, 256).generatedMinMiB == null,
                "valid zero initial heap keeps JVM ergonomics and suppresses generated Xms");
        check(HeapArguments.resolve(Arrays.asList("-Xmx1g", "-Xmx2g"), 4096, 256).effectiveMaxBytes == 2147483648L, "last JVM heap flag wins");
        expectInvalid(Arrays.asList("-Xmx128m", "-Xms256m"));
        expectInvalid(Collections.singletonList("-Xmx0"));
        expectInvalid(Collections.singletonList("-Xmx999999999999999999999999g"));
        expectInvalid(Collections.singletonList("-Xmx-2g"));
        expectInvalid(Collections.singletonList("-Xmx"));
        expectInvalid(Collections.singletonList("-Xmx1.5g"));

        Path temp = Files.createTempDirectory("hclcore-regression-");
        try {
            File java = temp.resolve("java").toFile();
            File run = temp.resolve("game").toFile();
            check(java.mkdirs() && run.mkdirs(), "fixture directories");
            File jvm = new File(java, "libjvm.so");
            check(jvm.createNewFile(), "fixture runtime");
            check(LaunchPreflight.inspect(java, jvm, run, true, 1280, 720).isEmpty(), "ready runtime accepted");
            check(LaunchPreflight.inspect(java, new File(java, "missing"), run, false, 0, 0).size() == 3, "runtime, renderer and resolution errors collected");
            boolean thrown = false;
            try { LaunchPreflight.requireReady(Collections.singletonList("missing runtime")); }
            catch (java.io.IOException expected) { thrown = true; }
            check(thrown, "preflight blocks native launch");
            LaunchTrace trace = new LaunchTrace();
            trace.put("version", "1.21\nforged: true");
            trace.stage("preflight");
            trace.stage("command");
            trace.write(temp.toFile());
            String report = new String(Files.readAllBytes(temp.resolve(LaunchTrace.REPORT_FILE)), StandardCharsets.UTF_8);
            check(!report.contains("\nforged:"), "metadata cannot forge report rows");
            check(report.contains("preflight") && report.contains("command"), "stages recorded");
            trace.write(temp.toFile());
            try (java.util.stream.Stream<Path> files = Files.list(temp)) {
                check(files.noneMatch(p -> p.toString().endsWith(".tmp")), "atomic report leaves no temp file");
            }
            check(LauncherStorage.games(temp.toFile()).getParentFile().getName().equals("HCL"), "shared root is exactly HCL");
            check(!LauncherStorage.games(temp.toFile()).equals(LauncherStorage.legacyGames(temp.toFile())), "legacy isolated");
            for (String name : new String[] {"..", "../other", "a/b", "a\\b", "D:other", "", ".", "a\u0000b"}) {
                boolean rejected = false;
                try { LauncherStorage.instance(temp.toFile(), name); }
                catch (IllegalArgumentException expected) { rejected = true; }
                check(rejected, "instance path cannot escape storage root");
            }
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(temp)) {
                for (Path path : (Iterable<Path>) paths.sorted(java.util.Comparator.reverseOrder())::iterator) Files.delete(path);
            }
        }
        System.out.println("HCLCore: " + checks + " regression checks passed.");
    }

    private static void expectInvalid(java.util.List<String> args) {
        boolean rejected = false;
        try { HeapArguments.resolve(args, 2048, 256); }
        catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "invalid heap rejected: " + args);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
