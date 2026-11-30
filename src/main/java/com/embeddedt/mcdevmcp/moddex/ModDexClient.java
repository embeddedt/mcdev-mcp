package com.embeddedt.mcdevmcp.moddex;

import com.embeddedt.mcdevmcp.Constants;
import com.github.benmanes.caffeine.cache.AsyncLoadingCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static com.embeddedt.mcdevmcp.utils.ZsonValues.map;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;

/** Client for the public ModDex API (https://moddex.gg/api/docs). */
final class ModDexClient {
    private static final String BASE_URL = "https://moddex.gg/api/v2";
    private static final String CLIENT_ID = "mcdev-mcp/" + Constants.VERSION;

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final AsyncLoadingCache<String, Map<String, ZsonValue>> CACHE = Caffeine.newBuilder()
            .maximumSize(200)
            .expireAfterWrite(Duration.ofMinutes(5))
            .buildAsync((path, executor) -> fetch(path));

    private ModDexClient() {}

    /** Fetches {@code path} (relative to {@code /api/v2}), failing with a {@link ModDexException}. */
    static CompletableFuture<Map<String, ZsonValue>> get(String path) {
        return CACHE.get(path);
    }

    static Map<String, ZsonValue> getNow(String path) {
        try {
            return get(path).join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw e;
        }
    }

    /** The full project for a CurseForge or Modrinth project ID or slug. */
    static Map<String, ZsonValue> lookupProject(Platform platform, String project, ProjectType type,
                                                boolean includeDescription) {
        String value = project.strip();
        if (value.isEmpty()) {
            throw new ModDexException("`project` must not be empty.");
        }
        String path = "/lookup/" + platform + "/" + urlEncode(value) + "?type=" + type
                + (includeDescription ? "&include=description" : "");
        Map<String, ZsonValue> data = map(getNow(path), "data");
        if (data == null) {
            throw new ModDexException("ModDex returned no project for " + platform + " " + value + ".");
        }
        return data;
    }

    static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static CompletableFuture<Map<String, ZsonValue>> fetch(String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(BASE_URL + path))
                .header("X-Client", CLIENT_ID)
                .header("Accept", "application/json")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();
        return CLIENT.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .exceptionally(e -> {
                    Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
                    throw new ModDexException("Failed to reach ModDex: " + cause);
                })
                .thenApply(ModDexClient::interpret);
    }

    private static Map<String, ZsonValue> interpret(HttpResponse<String> response) {
        Map<String, ZsonValue> json;
        try {
            json = Zson.parseString(response.body());
        } catch (RuntimeException e) {
            json = null;
        }
        int status = response.statusCode();
        if (status == 200 && json != null) {
            return json;
        }

        String message = json == null ? null : str(json, "message");
        if (message == null) {
            String body = response.body();
            message = body.length() > 300 ? body.substring(0, 300) + "..." : body;
        }
        StringBuilder sb = new StringBuilder("ModDex returned HTTP ").append(status).append(": ").append(message);
        String hint = json == null ? null : str(json, "hint");
        if (hint != null) {
            sb.append(' ').append(hint);
        }
        if (status == 429 || status == 503) {
            response.headers().firstValue("retry-after")
                    .ifPresent(s -> sb.append(" Retry after ").append(s).append("s."));
        }
        throw new ModDexException(sb.toString());
    }
}
