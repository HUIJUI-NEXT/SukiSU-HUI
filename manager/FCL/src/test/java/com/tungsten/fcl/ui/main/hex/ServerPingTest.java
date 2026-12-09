package com.tungsten.fcl.ui.main.hex;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Loopback-only protocol regression tests; no external server, DNS, Android UI, or timing benchmark. */
public class ServerPingTest {

    private static final String STATUS = "{\"version\":{\"name\":\"test\"},"
            + "\"players\":{\"online\":3,\"max\":20},"
            + "\"description\":{\"text\":\"§aHCL\",\"extra\":[{\"text\":\" Pro\"}]}}";

    @Test public void parsesDefaultAndExplicitPorts() {
        assertEquals("example.test:25565", ServerPing.parseAddress(" example.test ").address());
        assertEquals("example.test:12345", ServerPing.parseAddress("example.test:12345").address());
    }

    @Test public void roundTripsBracketedIpv6() {
        assertEquals("[::1]:25565", ServerPing.parseAddress("[::1]:25565").address());
        assertEquals("[::1]:25565", ServerPing.parseAddress("::1").address());
        assertEquals("[fe80::1%wlan0]:25566",
                ServerPing.parseAddress("[fe80::1%wlan0]:25566").address());
    }

    @Test public void rejectsInvalidExplicitPortsInsteadOfConnectingToDefault() {
        for (String input : new String[]{"server:0", "server:65536", "server:-1",
                "server:abc", "server:", "server:+1", "[::1]:0", "[::1]:65536"}) {
            assertEquals(input, "", ServerPing.parseAddress(input).host);
        }
    }

    @Test public void rejectsMalformedInputAndUrls() {
        for (String input : new String[]{"", "https://server:25565", "bad host",
                "[::1", "[::1]garbage", "[::1]:25565/suffix", "a\nb", "server?query"}) {
            assertEquals(input, "", ServerPing.parseAddress(input).host);
        }
    }

    @Test public void validatesEchoAndParsesStatus() throws Exception {
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            sendStatus(socket, STATUS);
            byte[] ping = readFrame(socket.getInputStream());
            writeFrame(socket.getOutputStream(), ping);
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertTrue(result.error, result.ok);
            assertTrue(result.pongVerified);
            assertTrue(result.latencyMs >= 0);
            assertEquals("test", result.versionName);
            assertEquals(3, result.online);
            assertEquals(20, result.max);
            assertEquals("HCL Pro", result.motd);
        }
    }

    @Test public void wrongPongPayloadCannotBecomeVerifiedLatency() throws Exception {
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            sendStatus(socket, STATUS);
            byte[] ping = readFrame(socket.getInputStream());
            ping[ping.length - 1] ^= 1;
            writeFrame(socket.getOutputStream(), ping);
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertTrue(result.error, result.ok);
            assertFalse(result.pongVerified);
            assertTrue(result.latencyMs >= 0);
        }
    }

    @Test public void wrongPongPacketIdCannotBecomeVerifiedLatency() throws Exception {
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            sendStatus(socket, STATUS);
            byte[] ping = readFrame(socket.getInputStream());
            ping[0] = 0;
            writeFrame(socket.getOutputStream(), ping);
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertTrue(result.error, result.ok);
            assertFalse(result.pongVerified);
        }
    }

    @Test public void rejectsInvalidStatusJson() throws Exception {
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            sendStatus(socket, "not json");
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertFalse(result.ok);
            assertTrue(result.error.contains("JSON"));
        }
    }

    @Test public void rejectsOverflowedFrameVarint() throws Exception {
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            socket.getOutputStream().write(new byte[]{(byte) 0x80, (byte) 0x80,
                    (byte) 0x80, (byte) 0x80, 0x10});
            socket.getOutputStream().flush();
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertFalse(result.ok);
            assertTrue(result.error.contains("VarInt"));
        }
    }

    @Test public void rejectsOversizedStatusString() throws Exception {
        String oversized = "\"" + "x".repeat(32767 * 4) + "\"";
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            sendStatus(socket, oversized);
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertFalse(result.ok);
            assertTrue(result.error.contains("字符串长度"));
        }
    }

    @Test public void rejectsExcessivelyNestedJsonBeforeRecursiveParsing() throws Exception {
        String nested = "{\"description\":" + "[".repeat(70) + "0" + "]".repeat(70) + "}";
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            sendStatus(socket, nested);
        })) {
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 1500);
            assertFalse(result.ok);
            assertTrue(result.error.contains("嵌套过深"));
        }
    }

    @Test public void deadlineStopsSlowlyDrippedPacket() throws Exception {
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            OutputStream out = socket.getOutputStream();
            writeVarInt(out, 100);
            out.flush();
            for (int i = 0; i < 50; i++) {
                out.write(0);
                out.flush();
                Thread.sleep(40);
            }
        })) {
            long started = System.nanoTime();
            ServerPing.Result result = ServerPing.ping("127.0.0.1", server.port(), 200);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            assertFalse(result.ok);
            // A generous deadline check, not a performance claim. Per-read-only timeouts take ~2s here.
            assertTrue("Slow packet exceeded total budget: " + elapsedMs, elapsedMs < 1200);
        }
    }

    @Test public void cancelClosesActiveSocketAndSuppressesCallback() throws Exception {
        CountDownLatch accepted = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicInteger callbacks = new AtomicInteger();
        try (FakeServer server = new FakeServer(socket -> {
            readRequests(socket);
            accepted.countDown();
            if (socket.getInputStream().read() == -1) closed.countDown();
        })) {
            ServerPing.Query query = ServerPing.pingAsync("127.0.0.1", server.port(), 5000,
                    result -> callbacks.incrementAndGet());
            assertTrue(accepted.await(2, TimeUnit.SECONDS));
            query.cancel();
            assertTrue(query.isCancelled());
            assertTrue("Cancel must close socket before timeout", closed.await(2, TimeUnit.SECONDS));
            assertEquals(0, callbacks.get());
        }
    }

    @Test public void invalidPortReturnsFailureWithoutThrowing() {
        assertFalse(ServerPing.ping("127.0.0.1", -1, 100).ok);
        assertFalse(ServerPing.ping("127.0.0.1", 65536, 100).ok);
    }

    private interface Session {
        void serve(Socket socket) throws Exception;
    }

    private static final class FakeServer implements AutoCloseable {
        private final ServerSocket server;
        private final Thread worker;
        private volatile Socket client;

        FakeServer(Session session) throws IOException {
            server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            worker = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    client = socket;
                    socket.setSoTimeout(3000);
                    session.serve(socket);
                } catch (Exception expectedOnClose) {
                    // Client cancellation/timeout deliberately closes sockets while this fixture writes.
                }
            }, "HCL-Test-Server");
            worker.setDaemon(true);
            worker.start();
        }

        int port() {
            return server.getLocalPort();
        }

        @Override public void close() throws Exception {
            server.close();
            Socket socket = client;
            if (socket != null) socket.close();
            worker.interrupt();
            worker.join(1000);
        }
    }

    private static void readRequests(Socket socket) throws IOException {
        readFrame(socket.getInputStream()); // handshake
        readFrame(socket.getInputStream()); // status request
    }

    private static void sendStatus(Socket socket, String json) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        writeVarInt(body, 0);
        byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
        writeVarInt(body, utf8.length);
        body.write(utf8);
        writeFrame(socket.getOutputStream(), body.toByteArray());
    }

    private static void writeFrame(OutputStream out, byte[] body) throws IOException {
        writeVarInt(out, body.length);
        out.write(body);
        out.flush();
    }

    private static byte[] readFrame(InputStream in) throws IOException {
        int length = readVarInt(in);
        byte[] result = in.readNBytes(length);
        if (result.length != length) throw new IOException("truncated fixture frame");
        return result;
    }

    private static int readVarInt(InputStream in) throws IOException {
        int result = 0;
        for (int i = 0; i < 5; i++) {
            int part = in.read();
            if (part < 0) throw new IOException("fixture EOF");
            result |= (part & 127) << (7 * i);
            if ((part & 128) == 0) return result;
        }
        throw new IOException("fixture VarInt");
    }

    private static void writeVarInt(OutputStream out, int value) throws IOException {
        do {
            int part = value & 127;
            value >>>= 7;
            out.write(value == 0 ? part : part | 128);
        } while (value != 0);
    }
}
