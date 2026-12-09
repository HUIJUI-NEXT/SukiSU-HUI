/*
 * Hello Minecraft! Launcher
 * Copyright (C) 2020  huangyuhui <huanghongxun2008@126.com> and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.tungsten.fclcore.util.io;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;

public final class Unzipper {
    private final Path zipFile, dest;
    private boolean replaceExistentFile = false;
    private boolean terminateIfSubDirectoryNotExists = false;
    private String subDirectory = "/";
    private FileFilter filter = null;
    private Charset encoding = StandardCharsets.UTF_8;
    private ProgressCallback progressCallback = null;

    /**
     * Decompress the given zip file to a directory.
     *
     * @param zipFile the input zip file to be uncompressed
     * @param destDir the dest directory to hold uncompressed files
     */
    public Unzipper(Path zipFile, Path destDir) {
        this.zipFile = zipFile;
        this.dest = destDir;
    }

    /**
     * Decompress the given zip file to a directory.
     *
     * @param zipFile the input zip file to be uncompressed
     * @param destDir the dest directory to hold uncompressed files
     */
    public Unzipper(File zipFile, File destDir) {
        this(zipFile.toPath(), destDir.toPath());
    }

    /**
     * True if replace the existent files in destination directory,
     * otherwise those conflict files will be ignored.
     */
    public Unzipper setReplaceExistentFile(boolean replaceExistentFile) {
        this.replaceExistentFile = replaceExistentFile;
        return this;
    }

    /**
     * Will be called for every entry in the zip file.
     * Callback returns false if you want leave the specific file uncompressed.
     */
    public Unzipper setFilter(FileFilter filter) {
        this.filter = filter;
        return this;
    }

    /**
     * Will only uncompress files in the "subDirectory", their path will be also affected.
     * <p>
     * For example, if you set subDirectory to /META-INF, files in /META-INF/ will be
     * uncompressed to the destination directory without creating META-INF folder.
     * <p>
     * Default value: "/"
     */
    public Unzipper setSubDirectory(String subDirectory) {
        this.subDirectory = FileUtils.normalizePath(subDirectory);
        return this;
    }

    public Unzipper setEncoding(Charset encoding) {
        this.encoding = encoding;
        return this;
    }

    /**
     * 解压进度回调，可选。调用时机为每个文件条目处理完之后（含被过滤器跳过的）。
     */
    public Unzipper setProgressCallback(ProgressCallback progressCallback) {
        this.progressCallback = progressCallback;
        return this;
    }

    public Unzipper setTerminateIfSubDirectoryNotExists() {
        this.terminateIfSubDirectoryNotExists = true;
        return this;
    }

    /**
     * Decompress the given zip file to a directory.
     *
     * @throws IOException if zip file is malformed or filesystem error.
     */
    public void unzip() throws IOException {
        Path destination = dest.toAbsolutePath().normalize();
        Files.createDirectories(destination);
        // Resolve the destination once. This permits a caller to intentionally
        // choose a symlink as the destination itself while still preventing an
        // archive from redirecting writes through symlinks inside that directory.
        Path destinationRoot = destination.toRealPath();
        try (FileSystem fs = CompressingUtils.readonly(zipFile).setEncoding(encoding).setAutoDetectEncoding(true).build()) {
            Path root = fs.getPath(subDirectory);
            if (!root.isAbsolute() || (subDirectory.length() > 1 && subDirectory.endsWith("/")))
                throw new IllegalArgumentException("Subdirectory for unzipper must be absolute");

            if (terminateIfSubDirectoryNotExists && Files.notExists(root))
                return;

            // 条目总数通过一次轻量遍历统计（只走目录结构，不解压数据），过滤器不参与统计，
            // 避免带副作用的过滤器（如计算哈希）被重复执行
            long total = progressCallback == null ? 0 : countEntries(root);
            long[] done = {0};
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file,
                                                 BasicFileAttributes attrs) throws IOException {
                    String relativePath = root.relativize(file).toString();
                    Path destFile = resolveEntry(destinationRoot, relativePath, false);
                    ensureSafeExistingComponents(destinationRoot, destFile);
                    if (filter == null || filter.accept(file, false, destFile, relativePath)) {
                        // Recheck immediately before the write and ensure all
                        // parent directories are real directories, not links.
                        Path parent = destFile.getParent();
                        if (parent != null)
                            ensureDirectories(destinationRoot, parent);
                        ensureSafeExistingComponents(destinationRoot, destFile);
                        try {
                            Files.copy(file, destFile, replaceExistentFile ? new CopyOption[]{StandardCopyOption.REPLACE_EXISTING} : new CopyOption[]{});
                        } catch (FileAlreadyExistsException e) {
                            if (replaceExistentFile)
                                throw e;
                        }
                    }
                    if (progressCallback != null && total > 0)
                        progressCallback.onUpdate(++done[0], total, relativePath);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult preVisitDirectory(Path dir,
                                                         BasicFileAttributes attrs) throws IOException {
                    String relativePath = root.relativize(dir).toString();
                    Path dirToCreate = resolveEntry(destinationRoot, relativePath, true);
                    ensureSafeExistingComponents(destinationRoot, dirToCreate);
                    if (filter != null && !filter.accept(dir, true, dirToCreate, relativePath))
                        return FileVisitResult.SKIP_SUBTREE;
                    ensureDirectories(destinationRoot, dirToCreate);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }

    /** Resolve a ZIP-relative name without allowing absolute paths or traversal. */
    private static Path resolveEntry(Path destinationRoot, String relativePath, boolean directory) throws IOException {
        if (relativePath.isEmpty()) {
            if (directory)
                return destinationRoot;
            throw new IOException("Invalid empty ZIP entry path");
        }
        if (relativePath.startsWith("/") || relativePath.startsWith("\\")
                || relativePath.indexOf('\\') >= 0 || relativePath.indexOf(':') >= 0
                || relativePath.chars().anyMatch(Character::isISOControl))
            throw new IOException("Invalid ZIP entry path: " + relativePath);

        String[] segments = relativePath.split("/", -1);
        int segmentCount = segments.length;
        if (directory && segmentCount > 0 && segments[segmentCount - 1].isEmpty())
            segmentCount--;
        if (segmentCount == 0)
            throw new IOException("Invalid ZIP entry path: " + relativePath);
        for (int i = 0; i < segmentCount; i++) {
            if (segments[i].isEmpty() || ".".equals(segments[i]) || "..".equals(segments[i]))
                throw new IOException("Invalid ZIP entry path: " + relativePath);
        }

        Path target = destinationRoot;
        for (int i = 0; i < segmentCount; i++)
            target = target.resolve(segments[i]);
        target = target.normalize();
        if (!target.startsWith(destinationRoot) || target.equals(destinationRoot))
            throw new IOException("ZIP entry escapes destination directory: " + relativePath);
        return target;
    }

    /** Refuse symlinks and non-directory ancestors without following links. */
    private static void ensureSafeExistingComponents(Path root, Path target) throws IOException {
        if (!target.startsWith(root))
            throw new IOException("ZIP entry escapes destination directory: " + target);
        Path current = root;
        Path relative = root.relativize(target);
        int index = 0;
        int count = relative.getNameCount();
        for (Path part : relative) {
            current = current.resolve(part);
            index++;
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS))
                continue;
            BasicFileAttributes attributes = Files.readAttributes(current, BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink())
                throw new IOException("Refusing to extract through symbolic link: " + current);
            if (index < count && !attributes.isDirectory())
                throw new IOException("ZIP entry parent is not a directory: " + current);
        }
    }

    /** Create directories one component at a time and verify each without following links. */
    private static void ensureDirectories(Path root, Path directory) throws IOException {
        if (!directory.startsWith(root))
            throw new IOException("ZIP entry escapes destination directory: " + directory);
        Path current = root;
        for (Path part : root.relativize(directory)) {
            current = current.resolve(part);
            try {
                Files.createDirectory(current);
            } catch (FileAlreadyExistsException ignored) {
                // Validate below; an existing symlink must never be accepted.
            }
            BasicFileAttributes attributes = Files.readAttributes(current, BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink())
                throw new IOException("Refusing to extract through symbolic link: " + current);
            if (!attributes.isDirectory())
                throw new IOException("ZIP entry parent is not a directory: " + current);
        }
    }

    /**
     * 统计子目录内的文件条目数，只遍历目录结构，不解压数据
     */
    private long countEntries(Path root) throws IOException {
        long[] count = {0};
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                count[0]++;
                return FileVisitResult.CONTINUE;
            }
        });
        return count[0];
    }

    public interface FileFilter {
        boolean accept(Path zipEntry, boolean isDirectory, Path destFile, String entryPath) throws IOException;
    }

    public interface ProgressCallback {
        /**
         * @param done      已处理的文件条目数（含被过滤器跳过的）
         * @param total     文件条目总数
         * @param entryPath 当前条目相对于解压子目录的路径
         */
        void onUpdate(long done, long total, String entryPath);
    }
}
