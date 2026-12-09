package com.tungsten.fclcore.task;

import com.tungsten.fclcore.util.io.ChecksumMismatchException;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Exercises the real FileDownloadTask context without an HTTP endpoint or Android stubs. */
public class FileDownloadIntegrityTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private static final byte[] BODY = "verified body".getBytes(StandardCharsets.UTF_8);

    @Test
    public void wrongExplicitChecksumPreservesInstalledFileAndExceptionType() throws Exception {
        Path target = oldFile();
        Download download = new Download(target, new FileDownloadTask.IntegrityCheck("SHA-256", "0".repeat(64)));
        try {
            download.receive(BODY, null, true);
            fail("mismatch expected");
        } catch (ChecksumMismatchException mismatch) {
            assertEquals("SHA-256", mismatch.getAlgorithm());
            assertEquals("0".repeat(64), mismatch.getExpectedChecksum());
            assertEquals(hash("SHA-256"), mismatch.getActualChecksum());
        }
        assertEquals("old valid file", readUtf8(target));
    }

    @Test
    public void wrongProviderChecksumAlsoPreservesInstalledFile() throws Exception {
        Path target = oldFile();
        try {
            new Download(target, null).receive(BODY, "0".repeat(40), true);
            fail("provider mismatch expected");
        } catch (ChecksumMismatchException mismatch) {
            assertEquals("SHA-1", mismatch.getAlgorithm());
        }
        assertEquals("old valid file", readUtf8(target));
    }

    @Test
    public void explicitChecksumRetainsPriorityOverProviderFallback() throws Exception {
        Path target = oldFile();
        new Download(target, new FileDownloadTask.IntegrityCheck("SHA-256", hash("SHA-256")))
                .receive(BODY, "0".repeat(40), true);
        assertArrayEquals(BODY, Files.readAllBytes(target));
    }

    @Test
    public void validProviderChecksumPublishesVerifiedBody() throws Exception {
        Path target = oldFile();
        Download download = new Download(target, null);
        download.addIntegrityCheckHandler((pending, destination) -> {
            assertEquals("old valid file", readUtf8(destination));
            assertArrayEquals(BODY, Files.readAllBytes(pending));
        });
        download.receive(BODY, hash("SHA-1").toUpperCase(), true);
        assertArrayEquals(BODY, Files.readAllBytes(target));
    }

    @Test
    public void handlerFailureAndIncompleteContextDoNotReplaceTarget() throws Exception {
        Path target = oldFile();
        Download download = new Download(target, null);
        download.addIntegrityCheckHandler((pending, destination) -> { throw new IOException("invalid archive"); });
        try {
            download.receive(BODY, null, true);
            fail("handler must reject input");
        } catch (IOException expected) {
            assertEquals("invalid archive", expected.getMessage());
        }
        assertEquals("old valid file", readUtf8(target));
        new Download(target, null).receive(BODY, null, false);
        assertEquals("old valid file", readUtf8(target));
        assertTrue(Files.isRegularFile(target));
    }

    private Path oldFile() throws IOException {
        Path target = temporary.newFile("installed.jar").toPath();
        Files.write(target, "old valid file".getBytes(StandardCharsets.UTF_8));
        return target;
    }

    private static String readUtf8(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private static String hash(String algorithm) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(BODY));
    }

    private static final class Download extends FileDownloadTask {
        Download(Path target, IntegrityCheck integrity) throws Exception {
            super(new URL("https://example.invalid/file.jar"), target.toFile(), integrity, 1);
        }

        void receive(byte[] bytes, String providerHash, boolean complete) throws IOException {
            URLConnection connection = new URLConnection(new URL("https://example.invalid/file.jar")) {
                @Override public void connect() { }
            };
            try (Context context = getContext(connection, false, providerHash)) {
                context.write(bytes, 0, bytes.length);
                context.withResult(complete);
            }
        }
    }
}
