package com.tungsten.fclcore.mod.curse;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.tungsten.fclcore.download.ComponentVersionList;
import com.tungsten.fclcore.download.DownloadProvider;
import com.tungsten.fclcore.game.GameComponentType;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.NetworkUtils;
import com.tungsten.fclcore.util.io.ResponseCodeException;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Exercises real request assembly, response parsing and candidate fallback without a network. */
public class CurseForgeApiClientTest {
    private static final String OFFICIAL = "https://api.curseforge.com/v1/mods/123";
    private static final String MIRROR = "https://mirror.invalid/curseforge/v1/mods/123";
    private static final String SUCCESS = "{\"data\":{\"id\":123}}";
    private static final Type INTEGER_PAGES = new TypeToken<CurseForgeRemoteModRepository.Response<List<Integer>>>() { }.getType();

    @Test public void unconfiguredKeysSkipOfficialAndUseMirror() throws Exception {
        for (String key : new String[] { null, "", "  ", "null", " NULL " }) {
            Fixture fixture = new Fixture();
            fixture.add(OFFICIAL, 403, "must not be requested");
            FakeConnection mirror = fixture.add(MIRROR, 200, SUCCESS);
            CurseForgeApiClient client = fixture.client(key);
            assertTrue(client.isAvailable(fixture));

            assertEquals(123, client.<JsonObject>get(fixture, OFFICIAL, JsonObject.class)
                    .getAsJsonObject("data").get("id").getAsInt());
            assertEquals(List.of(MIRROR), fixture.opened);
            assertEquals("GET", mirror.getRequestMethod());
            assertEquals("application/json", mirror.getRequestProperty("Accept"));
            assertNull(mirror.getRequestProperty("X-API-KEY"));
            assertTrue(mirror.disconnected);
            assertTrue(mirror.inputClosed);
        }
    }

    @Test public void officialOnlyWithoutKeyIsUnavailableAndFailsClearly() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add(OFFICIAL, 403, "must not be requested");
        CurseForgeApiClient client = fixture.client("null");
        assertFalse(client.isAvailable(fixture));
        try {
            client.get(fixture, OFFICIAL, JsonObject.class);
            fail("An unavailable official API must not look like an empty successful response");
        } catch (IOException expected) {
            assertEquals(1, expected.getSuppressed().length);
            assertTrue(expected.getSuppressed()[0].getMessage().contains("requires an API key"));
        }
        assertTrue(fixture.opened.isEmpty());
    }

    @Test public void keyedOfficialRequestsFallBackForForbiddenAndServerErrors() throws Exception {
        for (int status : new int[] { 403, 500 }) {
            Fixture fixture = new Fixture();
            FakeConnection official = fixture.add(OFFICIAL, status, "failure");
            FakeConnection mirror = fixture.add(MIRROR, 200, SUCCESS);
            CurseForgeApiClient client = fixture.client(" local-test-key ");
            assertTrue(client.isAvailable(fixture));
            assertEquals(123, client.<JsonObject>get(fixture, OFFICIAL, JsonObject.class)
                    .getAsJsonObject("data").get("id").getAsInt());
            assertEquals(List.of(OFFICIAL, MIRROR), fixture.opened);
            assertEquals("local-test-key", official.getRequestProperty("X-API-KEY"));
            assertNull(mirror.getRequestProperty("X-API-KEY"));
            assertTrue(official.disconnected);
            assertTrue(mirror.disconnected);
            assertEquals(0, official.inputReads);
        }
    }

    @Test public void credentialsAreSentOnlyToExactHttpsOfficialOrigin() throws Exception {
        for (String url : new String[] {
                "https://api.curseforge.com.attacker.invalid/v1/mods/123",
                "https://api.curseforge.com@attacker.invalid/v1/mods/123",
                "https://user@api.curseforge.com/v1/mods/123",
                "http://api.curseforge.com/v1/mods/123",
                "https://api.curseforge.com:444/v1/mods/123",
                MIRROR
        }) {
            Fixture fixture = new Fixture();
            FakeConnection candidate = fixture.add(url, 200, SUCCESS);
            fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
            assertNull("Credentials leaked to " + url, candidate.getRequestProperty("X-API-KEY"));
        }
        Fixture fixture = new Fixture();
        FakeConnection official = fixture.add("https://API.CURSEFORGE.COM:443/v1/mods/123", 200, SUCCESS);
        fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
        assertEquals("local-test-key", official.getRequestProperty("X-API-KEY"));
    }

    @Test public void malformedOrMissingDataResponsesTryTheNextCandidate() throws Exception {
        for (String body : new String[] { "<html>temporary failure</html>", "{broken", "null", "[]", "{}", "{\"data\":null}" }) {
            Fixture fixture = new Fixture();
            FakeConnection broken = fixture.add(OFFICIAL, 200, body);
            FakeConnection mirror = fixture.add(MIRROR, 200, SUCCESS);
            JsonObject response = fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
            assertEquals(123, response.getAsJsonObject("data").get("id").getAsInt());
            assertEquals(List.of(OFFICIAL, MIRROR), fixture.opened);
            assertTrue(broken.disconnected);
            assertTrue(mirror.disconnected);
        }
    }

    @Test public void validEmptyResultsRemainSuccessful() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection empty = fixture.add(MIRROR, 200, "{\"data\":[],\"pagination\":{\"totalCount\":0}}");
        JsonObject response = fixture.client(null).get(fixture, OFFICIAL, JsonObject.class);
        assertEquals(0, response.getAsJsonArray("data").size());
        assertTrue(empty.disconnected);
    }

    @Test public void everyFailedCandidateIsRetainedInTheFinalException() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection official = fixture.add(OFFICIAL, 403, "failure");
        FakeConnection mirror = fixture.add(MIRROR, 500, "failure");
        try {
            fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
            fail("Failure must be reported after exhausting candidates");
        } catch (IOException expected) {
            assertEquals(2, expected.getSuppressed().length);
            assertEquals(403, ((ResponseCodeException) expected.getSuppressed()[0]).getResponseCode());
            assertEquals(500, ((ResponseCodeException) expected.getSuppressed()[1]).getResponseCode());
        }
        assertTrue(official.disconnected);
        assertTrue(mirror.disconnected);
    }

    @Test public void connectionOpenFailureDoesNotPreventMirrorFallback() throws Exception {
        Fixture fixture = new Fixture();
        fixture.add(OFFICIAL, 200, SUCCESS);
        fixture.add(MIRROR, 200, SUCCESS);
        fixture.openFailure = new IOException("unreachable official host");
        JsonObject result = fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
        assertEquals(123, result.getAsJsonObject("data").get("id").getAsInt());
        assertEquals(List.of(OFFICIAL, MIRROR), fixture.opened);
    }

    @Test public void onlyConfirmedNotFoundResponsesBecomeMissingResources() throws Exception {
        for (String key : new String[] { null, "local-test-key" }) {
            Fixture fixture = new Fixture();
            fixture.add(OFFICIAL, 404, "not found");
            fixture.add(MIRROR, 404, "not found");
            try {
                fixture.client(key).get(fixture, OFFICIAL, JsonObject.class);
                fail("Missing resources must be classified as not found");
            } catch (FileNotFoundException expected) {
                assertEquals(2, expected.getSuppressed().length);
            }
        }
        Fixture fixture = new Fixture();
        fixture.add(OFFICIAL, 404, "not found");
        fixture.add(MIRROR, 500, "temporary failure");
        try {
            fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
            fail("Mixed failures must remain retryable");
        } catch (IOException expected) {
            assertFalse(expected instanceof FileNotFoundException);
            assertEquals(2, expected.getSuppressed().length);
        }
    }

    @Test public void postRetriesTheSameUtf8JsonPayloadAndDoesNotForwardCredentials() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection official = fixture.add(OFFICIAL, 500, "failure");
        FakeConnection mirror = fixture.add(MIRROR, 200, "{\"data\":{\"exactMatches\":[]}}");
        Map<String, Object> payload = Map.of("fingerprints", List.of(123L, 4294967295L), "label", "中文");
        JsonObject response = fixture.client("local-test-key").post(fixture, OFFICIAL, payload, JsonObject.class);

        assertEquals(0, response.getAsJsonObject("data").getAsJsonArray("exactMatches").size());
        assertArrayEquals(official.output.toByteArray(), mirror.output.toByteArray());
        JsonObject sent = JsonParser.parseString(new String(mirror.output.toByteArray(), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(4294967295L, sent.getAsJsonArray("fingerprints").get(1).getAsLong());
        assertEquals("中文", sent.get("label").getAsString());
        for (FakeConnection connection : List.of(official, mirror)) {
            assertEquals("POST", connection.getRequestMethod());
            assertEquals("application/json; charset=utf-8", connection.getRequestProperty("Content-Type"));
            assertTrue(connection.getDoOutput());
            assertTrue(connection.outputClosed);
            assertTrue(connection.disconnected);
        }
        assertEquals("local-test-key", official.getRequestProperty("X-API-KEY"));
        assertNull(mirror.getRequestProperty("X-API-KEY"));
    }

    @Test public void redirectsAreFailuresAndDoNotForwardApiKeysOrPostBodies() throws Exception {
        for (int status : new int[] { 301, 302, 303, 307, 308 }) {
            Fixture fixture = new Fixture();
            FakeConnection redirect = fixture.add(OFFICIAL, status, "redirect must not be parsed");
            FakeConnection mirror = fixture.add(MIRROR, 200, SUCCESS);
            redirect.location = "https://attacker.invalid/collect";
            fixture.client("local-test-key").post(fixture, OFFICIAL, Map.of("fingerprints", List.of(123)), JsonObject.class);

            assertFalse(redirect.getInstanceFollowRedirects());
            assertFalse(mirror.getInstanceFollowRedirects());
            assertEquals(List.of(OFFICIAL, MIRROR), fixture.opened);
            assertEquals(0, redirect.inputReads);
            assertTrue(redirect.disconnected);
            assertArrayEquals(redirect.output.toByteArray(), mirror.output.toByteArray());
        }
    }

    @Test public void interruptedResponseClosesConnectionAndFallsBack() throws Exception {
        Fixture fixture = new Fixture();
        FakeConnection official = fixture.add(OFFICIAL, 200, SUCCESS);
        fixture.add(MIRROR, 200, SUCCESS);
        official.readFailure = new IOException("response interrupted");
        JsonObject response = fixture.client("local-test-key").get(fixture, OFFICIAL, JsonObject.class);
        assertEquals(123, response.getAsJsonObject("data").get("id").getAsInt());
        assertTrue(official.disconnected);
        assertEquals(List.of(OFFICIAL, MIRROR), fixture.opened);
    }

    @Test public void emptyCandidateListFailsWithoutOpeningAConnection() throws Exception {
        Fixture fixture = new Fixture();
        assertFalse(fixture.client(null).isAvailable(fixture));
        try {
            fixture.client(null).get(fixture, OFFICIAL, JsonObject.class);
            fail("No candidate must report an IO failure");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Unable to query CurseForge"));
            assertEquals(0, expected.getSuppressed().length);
        }
        assertTrue(fixture.opened.isEmpty());
    }

    @Test public void filePagesAdvanceByActualResponseSizeUntilAllResultsArrive() throws Exception {
        Fixture fixture = new Fixture();
        fixture.addPage(0, page(List.of(10, 20), 0, 3));
        fixture.addPage(2, page(List.of(30), 2, 3));

        List<Integer> files = fixture.client(null).getAllPages(fixture, OFFICIAL + "/files", INTEGER_PAGES);
        assertEquals(List.of(10, 20, 30), files);
        assertEquals(2, fixture.opened.size());
        for (String requested : fixture.opened) {
            assertTrue(requested.contains("pageSize=50"));
            assertFalse(requested.contains("pageSize=10000"));
        }
        assertTrue(fixture.opened.get(0).contains("index=0"));
        assertTrue(fixture.opened.get(1).contains("index=2"));
        assertTrue(fixture.connections.values().stream().allMatch(connection -> connection.disconnected));
    }

    @Test public void filePaginationStopsAtTenThousandWithoutExceedingApiIndexBudget() throws Exception {
        Fixture fixture = new Fixture();
        for (int index = 0; index < 10000; index += 50) {
            List<Integer> data = IntStream.range(index, index + 50).boxed().collect(Collectors.toList());
            fixture.addPage(index, page(data, index, 10001));
        }
        List<Integer> files = fixture.client(null).getAllPages(fixture, OFFICIAL + "/files", INTEGER_PAGES);
        assertEquals(10000, files.size());
        assertEquals(Integer.valueOf(0), files.get(0));
        assertEquals(Integer.valueOf(9999), files.get(9999));
        assertEquals(200, fixture.opened.size());
        assertTrue(fixture.opened.get(199).contains("index=9950"));
        assertTrue(fixture.opened.stream().allMatch(url -> url.contains("pageSize=50")));
    }

    @Test public void emptyPageBeforeReportedTotalFailsInsteadOfReturningPartialFiles() throws Exception {
        Fixture fixture = new Fixture();
        fixture.addPage(0, page(List.of(), 0, 1));
        try {
            fixture.client(null).getAllPages(fixture, OFFICIAL + "/files", INTEGER_PAGES);
            fail("An incomplete empty page must not silently truncate version choices");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("made no progress"));
        }
        assertEquals(1, fixture.opened.size());
    }

    @Test public void repeatedPageIndexFailsInsteadOfLoopingOrDuplicatingFiles() throws Exception {
        Fixture fixture = new Fixture();
        fixture.addPage(0, page(List.of(10), 0, 3));
        fixture.addPage(1, page(List.of(10), 0, 3));
        try {
            fixture.client(null).getAllPages(fixture, OFFICIAL + "/files", INTEGER_PAGES);
            fail("The next page must acknowledge the requested index");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("Invalid CurseForge file pagination"));
        }
        assertEquals(2, fixture.opened.size());
    }

    @Test public void invalidPaginationMetadataOrOversizePageFailsClearly() throws Exception {
        List<Integer> oversized = IntStream.range(0, 51).boxed().collect(Collectors.toList());
        for (String response : new String[] {
                "{\"data\":[1]}",
                page(List.of(1), 0, -1),
                page(List.of(1), 2, 10),
                page(oversized, 0, 51)
        }) {
            Fixture fixture = new Fixture();
            fixture.addPage(0, response);
            try {
                fixture.client(null).getAllPages(fixture, OFFICIAL + "/files", INTEGER_PAGES);
                fail("Invalid pagination must not be presented as a complete file list");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("Invalid CurseForge file pagination"));
            }
            assertEquals(1, fixture.opened.size());
        }
    }

    @Test public void emptyFileListWithZeroTotalCompletesAfterOnePage() throws Exception {
        Fixture fixture = new Fixture();
        fixture.addPage(0, page(List.of(), 0, 0));
        assertTrue(fixture.client(null).getAllPages(fixture, OFFICIAL + "/files", INTEGER_PAGES).isEmpty());
        assertEquals(1, fixture.opened.size());
    }

    private static String page(List<Integer> data, int index, int total) {
        return JsonUtils.GSON.toJson(Map.of("data", data, "pagination", Map.of(
                "index", index, "pageSize", 50, "resultCount", data.size(), "totalCount", total)));
    }

    private static final class Fixture implements DownloadProvider {
        final Map<String, FakeConnection> connections = new LinkedHashMap<>();
        final List<String> opened = new ArrayList<>();
        IOException openFailure;
        boolean pagination;

        FakeConnection add(String url, int status, String body) throws Exception {
            FakeConnection connection = new FakeConnection(new URL(url), status, body);
            connections.put(url, connection);
            return connection;
        }

        void addPage(int index, String body) throws Exception {
            pagination = true;
            add(NetworkUtils.withQuery(MIRROR + "/files", Map.of("pageSize", "50", "index", Integer.toString(index))), 200, body);
        }

        CurseForgeApiClient client(String key) {
            return new CurseForgeApiClient(key, url -> {
                opened.add(url.toExternalForm());
                if (openFailure != null && opened.size() == 1) throw openFailure;
                FakeConnection connection = connections.get(url.toExternalForm());
                if (connection == null) throw new IOException("Unexpected URL: " + url);
                return connection;
            });
        }

        @Override public List<URL> injectURLWithCandidates(String baseURL) {
            if (pagination) {
                return List.of(NetworkUtils.toURL(baseURL.replace("https://api.curseforge.com", "https://mirror.invalid/curseforge")));
            }
            return connections.values().stream().map(FakeConnection::getURL).collect(Collectors.toList());
        }
        @Override public String injectURL(String baseURL) { return baseURL; }
        @Override public List<URL> getVersionListURLs() { return List.of(); }
        @Override public List<URL> getAssetObjectCandidates(String assetObjectLocation) { return List.of(); }
        @Override public ComponentVersionList<?> getVersionList(GameComponentType componentType) { throw new UnsupportedOperationException(); }
        @Override public int getConcurrency() { return 1; }
    }

    private static final class FakeConnection extends HttpURLConnection {
        final int status;
        final byte[] body;
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        boolean disconnected;
        boolean inputClosed;
        boolean outputClosed;
        int inputReads;
        String location;
        IOException readFailure;

        FakeConnection(URL url, int status, String body) {
            super(url);
            this.status = status;
            this.body = body.getBytes(StandardCharsets.UTF_8);
        }

        @Override public int getResponseCode() { return status; }
        @Override public String getHeaderField(String name) { return "Location".equalsIgnoreCase(name) ? location : null; }
        @Override public InputStream getInputStream() throws IOException {
            inputReads++;
            if (readFailure != null) throw readFailure;
            return new ByteArrayInputStream(body) {
                @Override public void close() throws IOException {
                    inputClosed = true;
                    super.close();
                }
            };
        }
        @Override public OutputStream getOutputStream() {
            return new OutputStream() {
                @Override public void write(int value) { output.write(value); }
                @Override public void write(byte[] bytes, int offset, int length) { output.write(bytes, offset, length); }
                @Override public void close() { outputClosed = true; }
            };
        }
        @Override public void disconnect() { disconnected = true; }
        @Override public boolean usingProxy() { return false; }
        @Override public void connect() { }
    }
}
