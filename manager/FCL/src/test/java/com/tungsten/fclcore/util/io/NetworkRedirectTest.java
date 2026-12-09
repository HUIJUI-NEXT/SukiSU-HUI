package com.tungsten.fclcore.util.io;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Real redirect resolution over deterministic connections; no Android context or external network. */
public class NetworkRedirectTest {
    @Test public void permanentRedirectRetainsRangeAndIntermediateHeaders() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection initial = fixture.add("/old", 308, "/new file");
        FakeConnection destination = fixture.add("/new%20file", 206, null);
        initial.setRequestProperty("Range", "bytes=50-99");
        List<String> redirects = new ArrayList<>();
        List<Map<String, List<String>>> responses = new ArrayList<>();

        assertSame(destination, NetworkUtils.resolveConnection(initial, redirects, responses));
        assertTrue(initial.disconnected);
        assertFalse(destination.disconnected);
        assertEquals("bytes=50-99", destination.getRequestProperty("Range"));
        assertEquals(List.of("/new file"), redirects);
        assertEquals(1, responses.size());
        assertEquals(List.of("fixture-hash"), responses.get(0).get("x-bmclapi-hash"));
    }

    @Test public void missingAndBlankLocationsAreRecoverableIoFailures() throws Exception {
        for (String location : new String[] { null, "", "  " }) {
            Fixture fixture = new Fixture();
            FakeConnection initial = fixture.add("/old", 302, location);
            try {
                NetworkUtils.resolveConnection(initial);
                fail("Missing redirect destinations must be rejected");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("Missing Location"));
            }
            assertTrue(initial.disconnected);
            assertEquals(0, fixture.opened);
        }
    }

    @Test public void unsupportedRedirectSchemeIsRecoverableIoFailure() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection initial = fixture.add("/old", 302, "file:/private/data");
        try {
            NetworkUtils.resolveConnection(initial);
            fail("HTTP must not switch to a non-HTTP connection");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Unsupported HTTP redirect protocol"));
        }
        assertTrue(initial.disconnected);
    }

    @Test public void failedResponseDisconnectsTheActiveConnection() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection initial = fixture.add("/old", 302, "/unavailable");
        FakeConnection destination = fixture.add("/unavailable", 200, null);
        destination.failure = new IOException("response interrupted");
        try {
            NetworkUtils.resolveConnection(initial);
            fail("Response failure expected");
        } catch (IOException expected) {
            assertEquals("response interrupted", expected.getMessage());
        }
        assertTrue(initial.disconnected);
        assertTrue(destination.disconnected);
    }

    @Test public void loopingRedirectsHaveABoundedConnectionBudget() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection initial = fixture.add("/loop", 302, "/loop");
        try {
            NetworkUtils.resolveConnection(initial);
            fail("Redirect loop must stop");
        } catch (IOException expected) {
            assertEquals("Too much redirects", expected.getMessage());
        }
        assertEquals(20, fixture.opened);
        assertTrue(initial.disconnected);
    }

    @Test public void notModifiedResponseIsReturnedForCacheHandling() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection initial = fixture.add("/cached", 304, null);
        assertSame(initial, NetworkUtils.resolveConnection(initial));
        assertFalse(initial.disconnected);
        assertEquals(0, fixture.opened);
    }

    private static final class Fixture extends URLStreamHandler {
        final Map<String, FakeConnection> connections = new HashMap<>();
        int opened;

        FakeConnection add(String path, int code, String location) throws Exception {
            FakeConnection connection = new FakeConnection(new URL(null, "http://fixture.invalid" + path, this), code, location);
            connections.put(path, connection);
            return connection;
        }

        @Override protected URLConnection openConnection(URL url) throws IOException {
            opened++;
            FakeConnection connection = connections.get(url.getFile());
            if (connection == null) throw new IOException("Unexpected fixture URL: " + url);
            return connection;
        }
    }

    private static final class FakeConnection extends HttpURLConnection {
        final int code;
        final String location;
        boolean disconnected;
        IOException failure;

        FakeConnection(URL url, int code, String location) {
            super(url);
            this.code = code;
            this.location = location;
        }

        @Override public int getResponseCode() throws IOException {
            if (failure != null) throw failure;
            return code;
        }

        @Override public String getHeaderField(String name) {
            return "Location".equalsIgnoreCase(name) ? location : null;
        }

        @Override public Map<String, List<String>> getHeaderFields() {
            return Map.of("x-bmclapi-hash", List.of("fixture-hash"));
        }

        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
