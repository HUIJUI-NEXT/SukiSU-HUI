package com.tungsten.fclcore.mod.curse;

import static com.tungsten.fclcore.util.Logging.LOG;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.tungsten.fclcore.download.DownloadProvider;
import com.tungsten.fclcore.util.gson.JsonUtils;
import com.tungsten.fclcore.util.io.NetworkUtils;
import com.tungsten.fclcore.util.io.ResponseCodeException;

import java.io.IOException;
import java.io.FileNotFoundException;
import java.io.OutputStream;
import java.lang.reflect.Type;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Applies the same source policy to search, details, files and fingerprint requests. */
final class CurseForgeApiClient {
    private final String apiKey;
    private final ConnectionFactory connections;

    CurseForgeApiClient(String apiKey) {
        this(apiKey, NetworkUtils::createHttpConnection);
    }

    CurseForgeApiClient(String apiKey, ConnectionFactory connections) {
        String value = apiKey == null ? "" : apiKey.trim();
        this.apiKey = "null".equalsIgnoreCase(value) ? "" : value;
        this.connections = connections;
    }

    boolean isAvailable(DownloadProvider provider) {
        return !apiKey.isEmpty() || provider.injectURLWithCandidates("https://api.curseforge.com/v1/mods/search")
                .stream().anyMatch(url -> !isOfficial(url));
    }

    <T> T get(DownloadProvider provider, String url, Type responseType) throws IOException {
        return request(provider, url, null, responseType);
    }

    <T> T post(DownloadProvider provider, String url, Object payload, Type responseType) throws IOException {
        return request(provider, url, JsonUtils.GSON.toJson(payload).getBytes(StandardCharsets.UTF_8), responseType);
    }

    <T> List<T> getAllPages(DownloadProvider provider, String url, Type responseType) throws IOException {
        List<T> result = new ArrayList<>();
        int index = 0;
        while (index < 10000) {
            // Official API permits at most 50 entries per page and index + pageSize <= 10000.
            int pageSize = Math.min(50, 10000 - index);
            String pageUrl = NetworkUtils.withQuery(url, Map.of("pageSize", Integer.toString(pageSize), "index", Integer.toString(index)));
            CurseForgeRemoteModRepository.Response<List<T>> response = get(provider, pageUrl, responseType);
            CurseForgeRemoteModRepository.Pagination pagination = response.pagination();
            if (pagination == null || pagination.index() != index || pagination.totalCount() < 0
                    || response.data().size() > pageSize) {
                throw new IOException("Invalid CurseForge file pagination: " + pageUrl);
            }
            result.addAll(response.data());
            index += response.data().size();
            if (index >= Math.min(pagination.totalCount(), 10000)) return result;
            if (response.data().isEmpty()) throw new IOException("CurseForge file pagination made no progress: " + pageUrl);
        }
        return result;
    }

    private <T> T request(DownloadProvider provider, String url, byte[] body, Type responseType) throws IOException {
        List<URL> candidates = provider.injectURLWithCandidates(url);
        IOException failures = new IOException("Unable to query CurseForge: " + url);
        boolean attempted = false;
        boolean allNotFound = true;
        for (URL candidate : candidates) {
            // An unconfigured build can use a configured mirror without a guaranteed 403 first.
            if (isOfficial(candidate) && apiKey.isEmpty()) {
                failures.addSuppressed(new IOException("CurseForge official API requires an API key"));
                continue;
            }
            LOG.info("Fetching " + candidate);
            attempted = true;
            HttpURLConnection connection = null;
            try {
                connection = connections.open(candidate);
                // API redirects are failures: never forward a key or a POST body to another origin.
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod(body == null ? "GET" : "POST");
                connection.setRequestProperty("Accept", "application/json");
                if (isOfficial(candidate) && !apiKey.isEmpty()) {
                    connection.setRequestProperty("X-API-KEY", apiKey);
                }
                if (body != null) {
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    connection.setFixedLengthStreamingMode(body.length);
                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(body);
                    }
                }
                int status = connection.getResponseCode();
                if (status / 100 != 2) {
                    throw new ResponseCodeException(candidate, status);
                }
                String json = NetworkUtils.readData(connection);
                JsonElement envelope = JsonParser.parseString(json);
                if (!envelope.isJsonObject() || !envelope.getAsJsonObject().has("data")
                        || envelope.getAsJsonObject().get("data").isJsonNull()) {
                    throw new IOException("Missing CurseForge response data: " + candidate);
                }
                return JsonUtils.fromNonNullJson(json, responseType);
            } catch (IOException | JsonParseException e) {
                if (!(e instanceof ResponseCodeException)
                        || ((ResponseCodeException) e).getResponseCode() != 404) allNotFound = false;
                failures.addSuppressed(e);
                LOG.warning("Failed to query CurseForge: " + candidate + "\n" + e);
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
        if (attempted && allNotFound) {
            FileNotFoundException notFound = new FileNotFoundException("CurseForge resource not found: " + url);
            for (Throwable failure : failures.getSuppressed()) notFound.addSuppressed(failure);
            throw notFound;
        }
        throw failures;
    }

    private static boolean isOfficial(URL url) {
        return "https".equalsIgnoreCase(url.getProtocol())
                && "api.curseforge.com".equalsIgnoreCase(url.getHost())
                && (url.getPort() == -1 || url.getPort() == 443)
                && url.getUserInfo() == null;
    }

    interface ConnectionFactory {
        HttpURLConnection open(URL url) throws IOException;
    }
}
