package com.tungsten.fclcore.task;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.tungsten.fclcore.util.io.ChecksumMismatchException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Tests the adapter used by real FileDownloadTask publication paths; no network or Android Looper. */
public class FileDownloadCachePublicationTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void validCacheRunsChecksAndRetainsCache() throws Exception {
        Path cache = fixture("cache.bin", "verified new bytes");
        Path destination = fixture("installed.bin", "working old bytes");
        AtomicInteger checks = new AtomicInteger();
        FileDownloadTask.publishCachedResult(cache, destination, sha256(Files.readAllBytes(cache)), null,
                List.of((downloaded, target) -> {
                    checks.incrementAndGet();
                    assertEquals(destination, target);
                    assertArrayEquals(bytes("working old bytes"), Files.readAllBytes(destination));
                    assertArrayEquals(Files.readAllBytes(cache), Files.readAllBytes(downloaded));
                }));

        assertEquals(1, checks.get());
        assertArrayEquals(Files.readAllBytes(cache), Files.readAllBytes(destination));
        assertTrue("Cache stays available to other downloads", Files.isRegularFile(cache));
        assertNoPendingFiles();
    }

    @Test public void checksumRejectedCachePreservesInstalledFile() throws Exception {
        Path cache = fixture("cache.bin", "corrupt cached bytes");
        Path destination = fixture("installed.bin", "working old bytes");
        byte[] original = Files.readAllBytes(destination);
        try {
            FileDownloadTask.publishCachedResult(cache, destination, sha256(bytes("expected bytes")), null, Collections.emptyList());
            fail("A cached response must still satisfy the task's expected checksum");
        } catch (ChecksumMismatchException expected) {
            assertEquals("SHA-256", expected.getAlgorithm());
        }
        assertArrayEquals(original, Files.readAllBytes(destination));
        assertNoPendingFiles();
    }

    @Test public void handlerRejectedCachePreservesInstalledFile() throws Exception {
        Path cache = fixture("cache.bin", "malformed archive");
        Path destination = fixture("installed.bin", "working old bytes");
        byte[] original = Files.readAllBytes(destination);
        try {
            FileDownloadTask.publishCachedResult(cache, destination, sha256(Files.readAllBytes(cache)), null,
                    List.of((downloaded, target) -> { throw new IOException("archive rejected"); }));
            fail("Cache hits must not bypass archive or custom integrity handlers");
        } catch (IOException expected) {
            assertEquals("archive rejected", expected.getMessage());
        }
        assertArrayEquals(original, Files.readAllBytes(destination));
        assertNoPendingFiles();
    }

    @Test public void rejectedCacheDoesNotCreateMissingDestination() throws Exception {
        Path cache = fixture("cache.bin", "rejected cache");
        Path destination = temporary.getRoot().toPath().resolve("new-parent/installed.bin");
        try {
            FileDownloadTask.publishCachedResult(cache, destination, null, null,
                    List.of((downloaded, target) -> { throw new IOException("cached archive rejected"); }));
            fail("Rejected cache must not become an installed file");
        } catch (IOException expected) {
            assertEquals("cached archive rejected", expected.getMessage());
        }
        assertFalse(Files.exists(destination));
        assertTrue(Files.isRegularFile(cache));
        assertNoPendingFiles();
    }

    @Test public void mirrorCacheMustMatchResponseHashWhenNoAuthoritativeHashExists() throws Exception {
        Path cache = fixture("cache.bin", "corrupt mirror cache");
        Path destination = fixture("installed.bin", "working old bytes");
        byte[] original = Files.readAllBytes(destination);
        try {
            FileDownloadTask.publishCachedResult(cache, destination, null, "0".repeat(40), Collections.emptyList());
            fail("Mirror cache must satisfy the response's SHA-1");
        } catch (ChecksumMismatchException expected) {
            assertEquals("SHA-1", expected.getAlgorithm());
        }
        assertArrayEquals(original, Files.readAllBytes(destination));
        assertNoPendingFiles();
    }

    @Test public void mirrorHashCannotOverrideAuthoritativeChecksum() throws Exception {
        Path cache = fixture("cache.bin", "mirror bytes");
        Path destination = fixture("installed.bin", "working old bytes");
        byte[] original = Files.readAllBytes(destination);
        String mirrorHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(cache)));
        try {
            FileDownloadTask.publishCachedResult(cache, destination, sha256(bytes("authoritative bytes")), mirrorHash, Collections.emptyList());
            fail("A matching mirror hash must not override the official artifact checksum");
        } catch (ChecksumMismatchException expected) {
            assertEquals("SHA-256", expected.getAlgorithm());
        }
        assertArrayEquals(original, Files.readAllBytes(destination));
        assertNoPendingFiles();
    }

    private Path fixture(String name, String content) throws IOException {
        return Files.write(temporary.getRoot().toPath().resolve(name), bytes(content));
    }

    private static FileDownloadTask.IntegrityCheck sha256(byte[] bytes) throws Exception {
        return new FileDownloadTask.IntegrityCheck("SHA-256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private void assertNoPendingFiles() throws IOException {
        try (var paths = Files.walk(temporary.getRoot().toPath())) {
            assertEquals(0, paths.filter(path -> path.getFileName().toString().startsWith(".hcl-download-")).count());
        }
    }
}
