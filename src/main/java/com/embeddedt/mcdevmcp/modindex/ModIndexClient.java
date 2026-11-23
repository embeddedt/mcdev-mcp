package com.embeddedt.mcdevmcp.modindex;

import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;

/** Client for the GraphQL API of NeoForged's mod index (https://github.com/neoforged/WhatAmIForgingUp). */
final class ModIndexClient {
    static final String AUTH_ENV = "WAIFU_AUTH";
    private static final URI ENDPOINT = URI.create("https://waifu.neoforged.net/api/graphql");
    private static final String USER_AGENT = "mcdev-mcp/1.0 (+https://github.com/embeddedt/mcdev-mcp)";
    /** Long enough to ride out the anonymous one-request-per-minute window, short enough not to stall a tool call. */
    private static final Duration MAX_RATE_LIMIT_WAIT = Duration.ofSeconds(65);

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private static final Object LOCK = new Object();
    private static int remaining = -1;
    private static Instant resetAt = Instant.EPOCH;

    private ModIndexClient() {}

    record Response(Map<String, ZsonValue> body, OptionalInt remainingRequests, Duration resetsIn) {}

    static Response execute(String query, Optional<Map<String, ZsonValue>> variables) throws InterruptedException {
        var payload = Zson.object(Zson.entry("query", query));
        variables.ifPresent(v -> payload.put("variables", new ZsonValue(v)));
        String body = new Zson().withIndent("").withQuoteKeys(true).stringify(payload);

        // Requests are serialized so that a wait for the rate limit window holds back every other caller too.
        synchronized (LOCK) {
            awaitBudget();
            HttpResponse<String> response = send(body);
            if (response.statusCode() == 429) {
                awaitBudget();
                response = send(body);
            }
            return interpret(response);
        }
    }

    private static void awaitBudget() throws InterruptedException {
        if (remaining != 0) return;
        Duration wait = Duration.between(Instant.now(), resetAt);
        if (wait.isNegative()) return;
        if (wait.compareTo(MAX_RATE_LIMIT_WAIT) > 0) {
            throw new ModIndexException("Mod index rate limit exhausted; it resets in " + wait.toSeconds() + "s."
                    + authHint());
        }
        Thread.sleep(wait.toMillis() + 500);
    }

    private static HttpResponse<String> send(String body) throws InterruptedException {
        var builder = HttpRequest.newBuilder(ENDPOINT)
                .header("User-Agent", USER_AGENT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                // The server aborts queries after 30s, so anything longer is a network problem.
                .timeout(Duration.ofSeconds(45))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        authorization().ifPresent(auth -> builder.header("Authorization", auth));

        HttpResponse<String> response;
        try {
            response = CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new ModIndexException("Failed to reach the mod index: " + e.getMessage());
        }

        response.headers().firstValue("x-ratelimit-remaining").map(ModIndexClient::parseInt)
                .ifPresent(r -> remaining = r);
        response.headers().firstValue("x-ratelimit-reset").map(ModIndexClient::parseInt)
                .ifPresent(s -> resetAt = Instant.now().plusSeconds(s));
        if (response.statusCode() == 429) {
            remaining = 0;
        }
        return response;
    }

    private static Response interpret(HttpResponse<String> response) {
        int status = response.statusCode();
        Map<String, ZsonValue> json;
        try {
            json = Zson.parseString(response.body());
        } catch (RuntimeException e) {
            json = null;
        }
        String error = json == null ? null : str(json, "error");

        if (status == 429) {
            throw new ModIndexException("Mod index rate limit exceeded: " + error + authHint());
        }
        if (status == 401 || (status == 400 && error != null && error.contains("token"))) {
            String message = "The mod index rejected the credentials in " + AUTH_ENV + ": " + error + ".";
            if (authorization().map(a -> a.startsWith("Discord ")).orElse(false)) {
                message += " Discord tokens expire after about a week. Ask the user to sign in at"
                        + " https://waifu.neoforged.net again and set " + AUTH_ENV
                        + " to \"Discord <value of the discord-token cookie>\".";
            }
            throw new ModIndexException(message);
        }
        if (status != 200 || json == null) {
            String text = response.body();
            if (text.length() > 500) text = text.substring(0, 500) + "...";
            throw new ModIndexException("The mod index returned HTTP " + status + ": " + text);
        }

        Duration resetsIn = Duration.between(Instant.now(), resetAt);
        return new Response(json, remaining < 0 ? OptionalInt.empty() : OptionalInt.of(remaining),
                resetsIn.isNegative() ? Duration.ZERO : resetsIn);
    }

    /** The {@code Authorization} header: {@code Discord <oauth token>}, or a bare API token. */
    private static Optional<String> authorization() {
        String value = System.getenv(AUTH_ENV);
        if (value == null || value.isBlank()) return Optional.empty();
        value = value.strip();
        // API tokens are sent bare; tolerate the conventional prefix anyway.
        if (value.startsWith("Bearer ")) value = value.substring("Bearer ".length()).strip();
        return Optional.of(value);
    }

    private static String authHint() {
        return authorization().isPresent() ? "" : " Anonymous access allows about one request per minute;"
                + " setting " + AUTH_ENV + " raises the limit.";
    }

    private static Integer parseInt(String s) {
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
