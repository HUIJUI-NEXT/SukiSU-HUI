package com.tungsten.fclcore.task;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs the real parallel workers over controlled HTTP range connections, with no network or Looper. */
public class FileDownloadParallelFailureTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();
    private static final int TOTAL = 4 * 1024 * 1024 + 1;

    @Test public void uncheckedWorkerFailureNeverPublishesSparseCompletedLengthFile() throws Exception {
        RangeFixture fixture = new RangeFixture(true);
        Path destination = temporary.newFile("installed.bin").toPath();
        byte[] original = "working old bytes".getBytes(StandardCharsets.UTF_8);
        Files.write(destination, original);

        try {
            new Download(fixture.url(), destination).receiveParallel();
            fail("A worker failure must not publish a file with a missing middle chunk");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Parallel chunk download failed"));
            assertTrue(expected.getCause().getCause() instanceof IllegalStateException);
        }
        // The last chunk still reached TOTAL, reproducing the old size-only false success.
        assertEquals(1, fixture.completedTail.get());
        assertArrayEquals(original, Files.readAllBytes(destination));
    }

    @Test public void successfulWorkersPublishEveryRequestedByte() throws Exception {
        RangeFixture fixture = new RangeFixture(false);
        Path destination = temporary.getRoot().toPath().resolve("new.bin");
        new Download(fixture.url(), destination).receiveParallel();

        byte[] actual = Files.readAllBytes(destination);
        assertEquals(TOTAL, actual.length);
        for (int i = 0; i < actual.length; i++) {
            if (actual[i] != valueAt(i)) fail("Wrong byte at offset " + i);
        }
        assertEquals(1, fixture.completedTail.get());
    }

    private static byte valueAt(long offset) {
        return (byte) (offset % 251 + 1);
    }

    private static final class Download extends FileDownloadTask {
        private final URL source;

        Download(URL source, Path destination) {
            super(source, destination.toFile(), null, 1);
            this.source = source;
        }

        void receiveParallel() throws Exception {
            URLConnection initial = new URLConnection(source) {
                @Override public void connect() { }
            };
            try (Context context = getContext(initial, false, null)) {
                context.write(new byte[] { valueAt(0) }, 0, 1);
                assertTrue(downloadParallelRemainder(source, 1, TOTAL, null));
                context.withResult(true);
            }
        }

        @Override protected void updateProgressImmediately(double progress) { }
    }

    private static final class RangeFixture extends URLStreamHandler {
        final boolean failFirstChunk;
        final AtomicInteger completedTail = new AtomicInteger();

        RangeFixture(boolean failFirstChunk) {
            this.failFirstChunk = failFirstChunk;
        }

        URL url() throws Exception {
            // This existing provider UA branch needs no Android application context.
            return new URL(null, "http://fixture.baidupcs.com/file", this);
        }

        @Override protected URLConnection openConnection(URL url) {
            return new HttpURLConnection(url) {
                @Override public int getResponseCode() { return HTTP_PARTIAL; }

                private long[] range() {
                    String[] parts = getRequestProperty("Range").substring("bytes=".length()).split("-");
                    return new long[] { Long.parseLong(parts[0]), Long.parseLong(parts[1]) };
                }

                @Override public String getHeaderField(String name) {
                    long[] range = range();
                    return "Content-Range".equalsIgnoreCase(name)
                            ? "bytes " + range[0] + "-" + range[1] + "/" + TOTAL : null;
                }

                @Override public InputStream getInputStream() {
                    long[] range = range();
                    if (failFirstChunk && range[0] == 1)
                        throw new IllegalStateException("provider rejected chunk");
                    byte[] body = new byte[(int) (range[1] - range[0] + 1)];
                    for (int i = 0; i < body.length; i++) body[i] = valueAt(range[0] + i);
                    return new ByteArrayInputStream(body) {
                        @Override public void close() throws IOException {
                            if (range[1] == TOTAL - 1) completedTail.incrementAndGet();
                            super.close();
                        }
                    };
                }

                @Override public void disconnect() { }
                @Override public boolean usingProxy() { return false; }
                @Override public void connect() { }
            };
        }
    }
}
