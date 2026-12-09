package com.huijui.hcl.core.storage;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Copies missing legacy files only. The source is never changed, renamed or deleted. */
public final class MissingFileImporter {
    private MissingFileImporter() { }

    @FunctionalInterface
    public interface Mapping {
        /** Return a relative destination, or null to leave this source entry alone. */
        Path destination(Path relativeSource) throws IOException;
    }

    @FunctionalInterface
    public interface Copier {
        /** Write a complete pending file. It will be published only after this method succeeds. */
        void copy(Path source, Path pending) throws IOException;
    }

    public static synchronized Result importMissing(File legacy, File destination, Mapping mapping,
                                                     Copier copier) throws IOException {
        Result result = new Result();
        Path source = legacy.toPath().toAbsolutePath().normalize();
        Path target = destination.toPath().toAbsolutePath().normalize();
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) return result;
        if (Files.isSymbolicLink(source) || !Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Legacy controller source must be a real directory");
        }
        if (target.startsWith(source) || source.startsWith(target)) {
            throw new IOException("Legacy and product controller directories must not overlap");
        }
        // The shared external-storage mount itself may be an Android alias. Below
        // that common ancestor, neither FCL nor HCL may redirect the import.
        Path common = source.getParent();
        while (common != null && !target.startsWith(common)) common = common.getParent();
        Path sourceBase = common == null ? source.getRoot() : common;
        Path targetBase = common == null ? target.getRoot() : common;
        validateDirectories(sourceBase, source);
        ensureDirectories(targetBase, target);
        Path sourceReal = source.toRealPath();
        Path targetReal = target.toRealPath();
        if (targetReal.startsWith(sourceReal) || sourceReal.startsWith(targetReal)) {
            throw new IOException("Legacy and product controller directories must not overlap");
        }
        Files.walkFileTree(source, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Controller import cancelled");
                if (attributes.isSymbolicLink() || !attributes.isRegularFile()) {
                    result.skipped++;
                    return FileVisitResult.CONTINUE;
                }
                Path pending = null;
                try {
                    Path relative = mapping == null ? source.relativize(file) : mapping.destination(source.relativize(file));
                    if (relative == null) { result.skipped++; return FileVisitResult.CONTINUE; }
                    relative = relative.normalize();
                    if (relative.isAbsolute() || relative.toString().isEmpty() || relative.startsWith("..")) {
                        throw new IOException("Imported path escapes controller directory");
                    }
                    Path out = target.resolve(relative).normalize();
                    if (!out.startsWith(target)) throw new IOException("Imported path escapes controller directory");
                    ensureDirectories(target, out.getParent());
                    if (Files.exists(out, LinkOption.NOFOLLOW_LINKS)) {
                        result.skipped++;
                        return FileVisitResult.CONTINUE;
                    }
                    pending = Files.createTempFile(out.getParent(), ".hcl-import-", ".part");
                    if (copier == null) copyBytes(file, pending);
                    else copier.copy(file, pending);
                    // Intentionally omit ATOMIC_MOVE: some providers replace an existing target
                    // even without REPLACE_EXISTING when ATOMIC_MOVE is requested.
                    Files.move(pending, out);
                    pending = null;
                    result.copied.add(relative.toString());
                } catch (FileAlreadyExistsException e) {
                    result.skipped++;
                } catch (InterruptedIOException e) {
                    throw e;
                } catch (IOException | RuntimeException e) {
                    if (result.errors.size() < 64) result.errors.add(source.relativize(file) + ": " + e.getClass().getSimpleName());
                } finally {
                    if (pending != null) Files.deleteIfExists(pending);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path path, IOException error) {
                if (result.errors.size() < 64) result.errors.add(source.relativize(path) + ": " + error.getClass().getSimpleName());
                return FileVisitResult.CONTINUE;
            }
        });
        return result;
    }

    private static void ensureDirectories(Path root, Path parent) throws IOException {
        Path cursor = root;
        for (Path part : root.relativize(parent)) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor)) throw new IOException("Controller destination contains a symbolic link");
            if (!Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
                try { Files.createDirectory(cursor); }
                catch (FileAlreadyExistsException ignored) { }
            }
            if (!Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Controller destination is not a directory");
        }
    }

    private static void validateDirectories(Path root, Path directory) throws IOException {
        Path cursor = root;
        for (Path part : root.relativize(directory)) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor) || !Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Legacy controller source contains a symbolic link or non-directory");
            }
        }
    }

    public static void copyBytes(Path source, Path pending) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS));
             OutputStream out = new BufferedOutputStream(Files.newOutputStream(pending))) {
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Controller import cancelled");
                out.write(buffer, 0, count);
            }
        }
    }

    public static final class Result {
        private final List<String> copied = new ArrayList<>();
        private final List<String> errors = new ArrayList<>();
        private int skipped;
        public List<String> copied() { return Collections.unmodifiableList(copied); }
        public List<String> errors() { return Collections.unmodifiableList(errors); }
        public int skipped() { return skipped; }
    }
}
