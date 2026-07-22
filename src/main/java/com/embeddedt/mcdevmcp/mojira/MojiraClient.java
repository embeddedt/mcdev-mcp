package com.embeddedt.mcdevmcp.mojira;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Thin client for mojira.dev, a friendlier mirror of the official (slow, CORS-locked)
 * Minecraft bug tracker at bugs.mojang.com. See https://github.com/misode/mojira.dev
 */
public final class MojiraClient {
    private static final String BASE_URL = "https://mojira.dev";
    private static final String USER_AGENT = "mcdev-mcp/1.0 (+https://github.com/embeddedt/mcdev-mcp)";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final LoadingCache<String, Map<String, ZsonValue>> ISSUE_JSON_CACHE = Caffeine.newBuilder()
            .maximumSize(7)
            .expireAfterWrite(Duration.ofMinutes(20))
            .build(MojiraClient::fetchIssueJson);

    private static final LoadingCache<String, Document> ISSUE_PAGE_CACHE = Caffeine.newBuilder()
            .maximumSize(7)
            .expireAfterWrite(Duration.ofMinutes(20))
            .build(MojiraClient::fetchIssuePage);

    private MojiraClient() {}

    /** Fetches an issue as JSON from the public, CORS-enabled `/api/v1/issues/{key}` endpoint. */
    public static Map<String, ZsonValue> getIssueJson(String key) {
        return ISSUE_JSON_CACHE.get(key);
    }

    private static Map<String, ZsonValue> fetchIssueJson(String key) {
        String path = "/api/v1/issues/" + urlEncode(key);
        HttpResponse<String> response = requireOk(path, "No Mojira issue found for key '" + key + "'");
        return Zson.parseString(response.body());
    }

    /** Fetches and parses the issue list page, mojira.dev's only search surface (HTML, not JSON). */
    public static Document getSearchPage(String query, MojiraProject project, MojiraStatus status,
            MojiraResolution resolution, MojiraSort sort) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("search", query);
        params.put("project", project != null ? project.toString() : null);
        params.put("status", status != null ? status.queryValue() : null);
        params.put("resolution", resolution != null ? resolution.queryValue() : null);
        params.put("sort", sort != null ? sort.queryValue() : null);

        String path = "/" + buildQueryString(params);
        HttpResponse<String> response = requireOk(path, null);
        return Jsoup.parse(response.body(), BASE_URL);
    }

    /**
     * Fetches and parses the HTML issue page. Unlike {@link #getIssueJson}, this includes
     * comments (not exposed by the JSON API) - the server renders the full comment list into
     * the page, with only the middle of long threads CSS-hidden, so this sees everything.
     */
    public static Document getIssuePage(String key) {
        return ISSUE_PAGE_CACHE.get(key);
    }

    private static Document fetchIssuePage(String key) {
        String path = "/" + urlEncode(key);
        HttpResponse<String> response = requireOk(path, "No Mojira issue found for key '" + key + "'");
        return Jsoup.parse(response.body(), BASE_URL);
    }

    private static HttpResponse<String> send(String path) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(BASE_URL + path))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/html")
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        try {
            return CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new RuntimeException("Failed to reach mojira.dev: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Request to mojira.dev was interrupted", e);
        }
    }

    /**
     * Sends the request and validates the response, treating a 404 as a not-found error with
     * {@code notFoundMessage} (or, if null, as an ordinary unexpected-status error).
     */
    private static HttpResponse<String> requireOk(String path, String notFoundMessage) {
        HttpResponse<String> response = send(path);
        if (response.statusCode() == 404 && notFoundMessage != null) {
            throw new IllegalArgumentException(notFoundMessage);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("mojira.dev returned HTTP " + response.statusCode() + " for " + path);
        }
        return response;
    }

    /** Joins non-null, non-empty entries into a URL-encoded {@code ?a=b&c=d} query string. */
    private static String buildQueryString(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String value = entry.getValue();
            if (value == null || value.isEmpty()) continue;
            sb.append(sb.isEmpty() ? '?' : '&');
            sb.append(urlEncode(entry.getKey())).append('=').append(urlEncode(value));
        }
        return sb.toString();
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
