package com.tungsten.fcl.ui.main.hex;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Bounded, interruptible maintenance IO. Never follows directory symlinks. */
final class MaintenanceFiles {
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final int MAX_ENTRIES = 250_000;
    private static final long STORAGE_RESERVE = 64L * 1024 * 1024;
    private static final long MAX_RESTORE_BYTES = 64L * 1024 * 1024 * 1024;

    private MaintenanceFiles() { }

    static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedIOException("操作已取消");
        }
    }

    static long directorySize(File directory, Set<String> skipTopNames) throws IOException {
        Path root = directory.toPath();
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(root)) return 0;
        final long[] bytes = {0};
        walk(root, skipTopNames, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile()) bytes[0] += attrs.size();
                return FileVisitResult.CONTINUE;
            }
        });
        return bytes[0];
    }

    static long archiveDirectory(File directory, File destination, String prefix,
                                 Set<String> skipTopNames) throws IOException {
        validateSegment(prefix);
        Path source = directory.toPath().toRealPath();
        if (Files.isSymbolicLink(directory.toPath()) || !Files.isDirectory(source)) {
            throw new IOException("备份来源不是普通目录");
        }
        Path output = destination.toPath().toAbsolutePath().normalize();
        Files.createDirectories(output.getParent());
        if (output.getParent().toRealPath().startsWith(source)) {
            throw new IOException("备份不能写入来源目录内部");
        }
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw new IOException("备份已存在，请重试");
        Path partial = Files.createTempFile(output.getParent(), ".hcl-backup-", ".part");
        final long[] count = {0};
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(partial)))) {
                zip.setLevel(Deflater.BEST_SPEED);
                byte[] buffer = new byte[BUFFER_SIZE];
                walk(source, skipTopNames, new SimpleFileVisitor<Path>() {
                    private String name(Path path) throws IOException {
                        String relative = source.relativize(path).toString().replace(File.separatorChar, '/');
                        String name = relative.isEmpty() ? prefix : prefix + "/" + relative;
                        validateEntryName(name);
                        return name;
                    }

                    @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                            throws IOException {
                        zip.putNextEntry(new ZipEntry(name(dir) + "/"));
                        zip.closeEntry();
                        return FileVisitResult.CONTINUE;
                    }

                    @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                            throws IOException {
                        if (attrs.isSymbolicLink()) return FileVisitResult.CONTINUE;
                        if (!attrs.isRegularFile()) throw new IOException("不支持的备份文件：" + file.getFileName());
                        ZipEntry entry = new ZipEntry(name(file));
                        entry.setTime(attrs.lastModifiedTime().toMillis());
                        zip.putNextEntry(entry);
                        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                            int read;
                            while ((read = in.read(buffer)) != -1) {
                                checkCancelled();
                                zip.write(buffer, 0, read);
                            }
                        }
                        zip.closeEntry();
                        count[0]++;
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
            checkCancelled();
            // Publish only a finished archive; never overwrite an existing backup.
            Files.move(partial, output);
            return count[0];
        } finally {
            Files.deleteIfExists(partial);
        }
    }

    static RestoreResult restoreWorlds(File archive, File savesDirectory, String stamp) throws IOException {
        Files.createDirectories(savesDirectory.toPath());
        Path saves = savesDirectory.toPath().toRealPath();
        Set<String> worlds = new LinkedHashSet<>();
        Set<String> names = new HashSet<>();
        Set<String> levelFiles = new HashSet<>();
        long limit = Math.min(MAX_RESTORE_BYTES, saves.toFile().getUsableSpace() - STORAGE_RESERVE);
        if (limit <= 0) throw new IOException("存储空间不足，请至少预留 64 MB");
        Path stage = null;
        boolean preserveStage = false;
        int fileCount = 0;
        List<Path[]> moved = new ArrayList<>();
        List<Path> installed = new ArrayList<>();
        List<String> retained = new ArrayList<>();
        try (ZipFile zip = new ZipFile(archive)) {
            long expectedBytes = 0;
            int entriesCount = 0;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                checkCancelled();
                if (++entriesCount > MAX_ENTRIES) throw new IOException("备份文件数量过多");
                ZipEntry entry = entries.nextElement();
                String name = validateEntryName(entry.getName());
                if (!names.add(name.toLowerCase(Locale.ROOT))) throw new IOException("备份包含重复路径：" + name);
                int slash = name.indexOf('/');
                if (slash < 0 && !entry.isDirectory()) throw new IOException("备份缺少世界顶层目录");
                String world = slash < 0 ? name : name.substring(0, slash);
                if (world.startsWith(".hcl-restore-")) throw new IOException("备份世界名称保留给系统使用");
                worlds.add(world);
                if (worlds.size() > 1000) throw new IOException("一次最多还原 1000 个世界");
                if (!entry.isDirectory() && name.equals(world + "/level.dat")) levelFiles.add(world);
                if (entry.getSize() > 0) {
                    if (entry.getSize() > limit - expectedBytes) throw new IOException("备份解压后超出可用空间或 64 GB 限制");
                    expectedBytes += entry.getSize();
                }
            }
            if (worlds.isEmpty() || !levelFiles.containsAll(worlds)) {
                throw new IOException("备份中的每个世界都必须包含 level.dat");
            }
            stage = Files.createTempDirectory(saves, ".hcl-restore-");
            entries = zip.entries();
            byte[] buffer = new byte[BUFFER_SIZE];
            long actualBytes = 0;
            while (entries.hasMoreElements()) {
                checkCancelled();
                ZipEntry entry = entries.nextElement();
                Path output = stage.resolve(validateEntryName(entry.getName())).normalize();
                if (!output.startsWith(stage)) throw new IOException("备份路径越界");
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                    continue;
                }
                Files.createDirectories(output.getParent());
                CRC32 crc = new CRC32();
                long entryBytes = 0;
                try (InputStream in = new BufferedInputStream(zip.getInputStream(entry));
                     OutputStream out = new BufferedOutputStream(Files.newOutputStream(output))) {
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        checkCancelled();
                        if (read > limit - actualBytes) throw new IOException("备份展开数据超过安全空间限制");
                        actualBytes += read;
                        entryBytes += read;
                        crc.update(buffer, 0, read);
                        out.write(buffer, 0, read);
                    }
                }
                if ((entry.getSize() >= 0 && entryBytes != entry.getSize())
                        || (entry.getCrc() >= 0 && crc.getValue() != entry.getCrc())) {
                    throw new IOException("备份校验失败：" + entry.getName());
                }
                fileCount++;
            }
            checkCancelled();
            // Validation and extraction finished. Keep this short commit/rollback phase uninterruptible.
            try {
                for (String world : worlds) {
                    Path target = saves.resolve(world);
                    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                        Path previous = saves.resolve(previousWorldName(world, stamp));
                        Files.move(target, previous);
                        moved.add(new Path[]{target, previous});
                        retained.add(previous.getFileName().toString());
                    }
                    Files.move(stage.resolve(world), target);
                    installed.add(target);
                }
            } catch (IOException failure) {
                for (int i = installed.size() - 1; i >= 0; i--) {
                    Path target = installed.get(i);
                    try { Files.move(target, stage.resolve(target.getFileName())); }
                    catch (IOException rollbackFailure) { failure.addSuppressed(rollbackFailure); preserveStage = true; }
                }
                for (int i = moved.size() - 1; i >= 0; i--) {
                    try { Files.move(moved.get(i)[1], moved.get(i)[0]); }
                    catch (IOException rollbackFailure) { failure.addSuppressed(rollbackFailure); preserveStage = true; }
                }
                if (preserveStage) throw new IOException("还原提交失败；保留恢复目录：" + stage + "；旧世界备份：" + retained, failure);
                throw new IOException("还原失败，旧世界已恢复原位", failure);
            }
            return new RestoreResult(fileCount, retained);
        } finally {
            if (stage != null && !preserveStage) deleteOwnedTree(stage);
        }
    }

    private static String previousWorldName(String world, String stamp) throws IOException {
        String suffix = ".pre-restore-" + stamp + "-" + UUID.randomUUID().toString().substring(0, 8);
        // Android filesystems normally cap one filename at 255 UTF-8 bytes.
        // Keep the restored world's name intact; shorten only its retained backup.
        int budget = 255 - suffix.getBytes(StandardCharsets.UTF_8).length;
        if (budget <= 0) throw new IOException("旧世界备份名称过长");
        int end = world.length();
        while (world.substring(0, end).getBytes(StandardCharsets.UTF_8).length > budget) {
            end = world.offsetByCodePoints(end, -1);
        }
        return world.substring(0, end) + suffix;
    }

    static CleanupResult clearCache(File cacheDirectory, File allowedDirectory) throws IOException {
        Path cache = cacheDirectory.toPath();
        if (Files.isSymbolicLink(cache)) throw new IOException("拒绝清理符号链接缓存目录");
        if (!Files.exists(cache, LinkOption.NOFOLLOW_LINKS)) return new CleanupResult(0, 0);
        Path root = cache.toRealPath();
        Path allowed = allowedDirectory.toPath().toRealPath();
        if (!root.startsWith(allowed) || !Files.isDirectory(root)) throw new IOException("缓存路径不在应用缓存目录内");
        final long[] freed = {0};
        final int[] failures = {0};
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                checkCancelled();
                if (!dir.toRealPath().startsWith(root)) throw new IOException("缓存目录越界");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                checkCancelled();
                try {
                    Files.delete(file);
                    if (attrs.isRegularFile()) freed[0] += attrs.size();
                } catch (IOException e) { failures[0]++; }
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFileFailed(Path file, IOException e) {
                failures[0]++;
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                checkCancelled();
                if (e != null) failures[0]++;
                if (!dir.equals(root)) {
                    try { Files.delete(dir); }
                    catch (IOException failure) { failures[0]++; }
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return new CleanupResult(freed[0], failures[0]);
    }

    static String readHead(File file, int maxLines, int maxCharacters) throws IOException {
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            int ch;
            int lines = 0;
            while ((ch = reader.read()) != -1) {
                if (result.length() >= maxCharacters || lines >= maxLines) {
                    result.append("\n…（预览已截断，完整日志见日志目录）");
                    break;
                }
                if ((result.length() & 1023) == 0) checkCancelled();
                result.append((char) ch);
                if (ch == '\n') lines++;
            }
        }
        return result.toString();
    }

    private static void walk(Path root, Set<String> skipTopNames, SimpleFileVisitor<Path> visitor) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            int entries;
            private void check(Path path) throws IOException {
                checkCancelled();
                if (++entries > MAX_ENTRIES || root.relativize(path).getNameCount() > 128) {
                    throw new IOException("目录包含过多文件或层级过深，已停止操作");
                }
            }
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                check(dir);
                if (!dir.equals(root) && root.relativize(dir).getNameCount() == 1
                        && skipTopNames != null && skipTopNames.contains(dir.getFileName().toString())) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return visitor.preVisitDirectory(dir, attrs);
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                check(file);
                return visitor.visitFile(file, attrs);
            }
            @Override public FileVisitResult visitFileFailed(Path file, IOException e) throws IOException { throw e; }
        });
    }

    private static String validateEntryName(String raw) throws IOException {
        if (raw == null || raw.isEmpty() || raw.length() > 4096 || raw.startsWith("/") || raw.indexOf('\\') >= 0) {
            throw new IOException("备份包含非法路径");
        }
        String name = raw.endsWith("/") ? raw.substring(0, raw.length() - 1) : raw;
        String[] parts = name.split("/", -1);
        if (parts.length > 128) throw new IOException("备份目录层级过深");
        for (String part : parts) validateSegment(part);
        return name;
    }

    private static void validateSegment(String segment) throws IOException {
        if (segment.isEmpty() || segment.equals(".") || segment.equals("..") || segment.indexOf(':') >= 0
                || segment.indexOf('/') >= 0 || segment.indexOf('\\') >= 0 || segment.indexOf('\0') >= 0) {
            throw new IOException("备份包含非法路径片段");
        }
    }

    private static void deleteOwnedTree(Path root) throws IOException {
        // Only used for a freshly created, private staging directory. No user worlds are deleted here.
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                if (e != null) throw e;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static final class RestoreResult {
        final int files;
        final List<String> retainedWorlds;
        RestoreResult(int files, List<String> retained) {
            this.files = files;
            this.retainedWorlds = Collections.unmodifiableList(new ArrayList<>(retained));
        }
    }

    static final class CleanupResult {
        final long freedBytes;
        final int failures;
        CleanupResult(long bytes, int failures) { this.freedBytes = bytes; this.failures = failures; }
    }
}
