package com.huijui.hcl.core.launch;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded runtime metadata IO and a deterministic, symlink-cycle-safe library walk. */
public final class RuntimeFiles {
    private RuntimeFiles() { }

    public static byte[] readBounded(File file, int limit) throws IOException {
        if (limit < 0) throw new IllegalArgumentException("Negative file limit");
        if (file.length() > limit) throw new IOException("File exceeds " + limit + " bytes: " + file);
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file.toPath()));
             ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limit, 4096))) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) {
                if (count > limit - out.size()) throw new IOException("File grew beyond " + limit + " bytes: " + file);
                out.write(buffer, 0, count);
            }
            return out.toByteArray();
        }
    }

    public static Map<String, String> readRelease(File javaHome) throws IOException {
        File release = new File(javaHome, "release");
        if (!release.isFile()) release = new File(javaHome, "jre/release");
        String text = new String(readBounded(release, 256 * 1024), StandardCharsets.UTF_8);
        Map<String, String> result = new LinkedHashMap<>();
        for (String line : text.split("\r?\n")) {
            int equals = line.indexOf('=');
            if (equals <= 0) continue;
            String key = line.substring(0, equals).trim();
            if (key.startsWith("#")) continue;
            String value = line.substring(equals + 1).trim();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            result.put(key, value);
        }
        return result;
    }

    public static ArrayList<File> sharedLibraries(File directory) throws IOException {
        List<Path> candidates = new ArrayList<>();
        // walkFileTree does not follow directory symlinks. A symlink back to an ancestor cannot recurse.
        Files.walkFileTree(directory.toPath(), new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) {
                if (path.getFileName().toString().endsWith(".so")
                        && (attributes.isRegularFile() || Files.isRegularFile(path))) candidates.add(path);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException failure) {
                return FileVisitResult.CONTINUE;
            }
        });
        candidates.sort(Comparator.comparing(Path::toString));
        Set<Path> visited = new LinkedHashSet<>();
        ArrayList<File> result = new ArrayList<>();
        for (Path path : candidates) {
            try {
                if (visited.add(path.toRealPath())) result.add(path.toFile());
            } catch (IOException ignored) {
                // A library removed during scanning is not a loadable candidate.
            }
        }
        return result;
    }
}
