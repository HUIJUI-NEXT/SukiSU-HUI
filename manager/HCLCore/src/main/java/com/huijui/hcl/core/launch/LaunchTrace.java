package com.huijui.hcl.core.launch;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/** A bounded, credential-free launch report. Callers add metadata, never the raw command. */
public final class LaunchTrace {
    public static final String REPORT_FILE = "hclpro-launch-plan.txt";
    private final long started = System.nanoTime();
    private final Map<String, String> metadata = new LinkedHashMap<>();
    private final Map<String, Long> stages = new LinkedHashMap<>();

    public synchronized void put(String key, Object value) {
        if (metadata.size() < 32) metadata.put(clean(key), clean(String.valueOf(value)));
    }

    public synchronized void stage(String name) {
        if (stages.size() < 32) stages.put(clean(name), Math.max(0, (System.nanoTime() - started) / 1000000));
    }

    public synchronized String render() {
        StringBuilder report = new StringBuilder("HCL Pro · Launch Engine v1\n");
        metadata.forEach((key, value) -> report.append(key).append(": ").append(value).append('\n'));
        report.append("\n阶段耗时（自规划开始，ms）\n");
        stages.forEach((key, value) -> report.append(key).append(": ").append(value).append('\n'));
        report.append("\n此报告不包含账号、访问令牌、服务器地址或原始启动命令。\n");
        return report.toString();
    }

    public void write(File logDirectory) throws IOException {
        Files.createDirectories(logDirectory.toPath());
        Path pending = Files.createTempFile(logDirectory.toPath(), "launch-plan-", ".tmp");
        try {
            Files.write(pending, render().getBytes(StandardCharsets.UTF_8));
            Path target = new File(logDirectory, REPORT_FILE).toPath();
            try {
                Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(pending, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static String clean(String text) {
        String cleaned = text.replaceAll("[\\p{Cntrl}]", " ");
        return cleaned.substring(0, Math.min(256, cleaned.length()));
    }
}
