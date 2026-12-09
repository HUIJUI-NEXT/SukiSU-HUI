package com.huijui.hcl.core.options;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Per-instance dirty keys merged into a fresh, bounded options snapshot at every commit. */
public final class OptionsStore {
    // Bounded lock striping serializes this core's writers without retaining every profile forever.
    private static final Object[] WRITE_LOCKS = new Object[64];
    static { for (int i = 0; i < WRITE_LOCKS.length; i++) WRITE_LOCKS[i] = new Object(); }

    @FunctionalInterface
    interface Committer { void replace(Path pending, Path target) throws IOException; }

    private final Path file;
    private final Committer committer;
    private OptionsDocument document = OptionsDocument.empty();
    private final Map<String, String> pending = new LinkedHashMap<>();

    public OptionsStore(Path gameDirectory) {
        this(gameDirectory, (staging, target) -> Files.move(staging, target,
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING));
    }

    OptionsStore(Path gameDirectory, Committer committer) {
        this.file = gameDirectory.toAbsolutePath().normalize().resolve("options.txt");
        this.committer = Objects.requireNonNull(committer);
    }

    public Path path() { return file; }

    /** On failure, both the last good document and unapplied changes remain available. */
    public synchronized boolean reload() throws IOException {
        Snapshot latest = read(realFile(false));
        boolean changed = !Arrays.equals(document.toUtf8(), latest.bytes);
        document = latest.document;
        return changed;
    }

    public synchronized String get(String key) {
        return pending.containsKey(key) ? pending.get(key) : document.get(key);
    }

    public synchronized void set(String key, String value) {
        OptionsDocument.validate(key, value);
        pending.put(key, value);
    }

    public synchronized void remove(String key) { set(key, null); }

    /** Returns whether bytes were written. A failed write keeps every dirty key for a later retry. */
    public synchronized boolean save() throws IOException {
        if (pending.isEmpty()) return false;
        interrupted();
        Path actual = realFile(true);
        Object lock = WRITE_LOCKS[Math.floorMod(actual.toString().hashCode(), WRITE_LOCKS.length)];
        synchronized (lock) {
            Snapshot latest = read(actual);
            OptionsDocument merged = latest.document.withChanges(pending);
            byte[] bytes = merged.toUtf8();
            if (Arrays.equals(latest.bytes, bytes)) {
                document = merged;
                pending.clear();
                return false;
            }
            Path staging = Files.createTempFile(actual.getParent(), ".hcl-options-", ".part");
            try {
                try (FileChannel channel = FileChannel.open(staging, StandardOpenOption.WRITE)) {
                    ByteBuffer buffer = ByteBuffer.wrap(bytes);
                    while (buffer.hasRemaining()) {
                        interrupted();
                        channel.write(buffer);
                    }
                    channel.force(true);
                }
                Snapshot current = read(actual);
                if (current.exists != latest.exists || !Arrays.equals(current.bytes, latest.bytes)) {
                    throw new IOException("options.txt changed while preparing the update; retry after the game saves");
                }
                interrupted();
                try { committer.replace(staging, actual); }
                catch (AtomicMoveNotSupportedException unsupported) {
                    throw new IOException("Storage cannot safely replace options.txt", unsupported);
                }
                document = merged;
                pending.clear();
                return true;
            } finally {
                Files.deleteIfExists(staging);
            }
        }
    }

    private Path realFile(boolean createParent) throws IOException {
        interrupted();
        Path parent = file.getParent();
        if (createParent) Files.createDirectories(parent);
        if (!Files.exists(parent, LinkOption.NOFOLLOW_LINKS)) return file;
        if (!Files.isDirectory(parent)) throw new IOException("Game directory is not a directory");
        // Explicit custom profile directories may be aliases; the options leaf itself may not be.
        return parent.toRealPath().resolve("options.txt");
    }

    private static Snapshot read(Path file) throws IOException {
        interrupted();
        BasicFileAttributes before;
        try { before = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
        catch (NoSuchFileException missing) { return new Snapshot(false, new byte[0]); }
        if (!before.isRegularFile() || before.isSymbolicLink()) throw new IOException("options.txt must be a regular file");
        if (before.size() > OptionsDocument.MAX_BYTES) throw new IOException("options.txt exceeds 1 MiB");
        byte[] bytes;
        try (InputStream in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) {
                interrupted();
                if (out.size() + count > OptionsDocument.MAX_BYTES) throw new IOException("options.txt exceeds 1 MiB");
                out.write(buffer, 0, count);
            }
            bytes = out.toByteArray();
        }
        BasicFileAttributes after = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!after.isRegularFile() || after.isSymbolicLink() || before.size() != after.size()
                || !before.lastModifiedTime().equals(after.lastModifiedTime())
                || !Objects.equals(before.fileKey(), after.fileKey())) {
            throw new IOException("options.txt changed while reading");
        }
        return new Snapshot(true, bytes);
    }

    private static void interrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Game options operation cancelled");
    }

    private static final class Snapshot {
        final boolean exists;
        final byte[] bytes;
        final OptionsDocument document;
        Snapshot(boolean exists, byte[] bytes) throws IOException {
            this.exists = exists;
            this.bytes = bytes;
            this.document = OptionsDocument.fromUtf8(bytes);
        }
    }
}
