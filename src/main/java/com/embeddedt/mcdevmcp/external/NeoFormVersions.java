package com.embeddedt.mcdevmcp.external;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Resolves Minecraft versions to {@code net.neoforged:neoform} artifact versions, by consulting
 * the module's {@code maven-metadata.xml}.
 *
 * <p>NeoForm only goes back to {@code 23w31a} (the first snapshot after 1.20.1); older versions
 * have no NeoForm build and callers should fall back to MCPConfig.
 */
public final class NeoFormVersions {
    private static final String METADATA_URL =
            "https://maven.neoforged.net/releases/net/neoforged/neoform/maven-metadata.xml";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    // A NeoForm build id is "<requested>[-<build suffix>]", where the build suffix is only ever
    // digits, dots and dashes (a plain counter like "1" or a timestamp like "20240808.144430").
    // Anything containing letters at that point is a *different*, more specific pre-release
    // label (e.g. "rc1", "pre2", "snapshot") that the caller didn't ask for.
    private static final Pattern BUILD_SUFFIX = Pattern.compile("\\d+(?:[.-]\\d+)*");

    // Single-entry cache: the whole metadata document is cheap to hold and refetch, and every
    // resolution needs the same list.
    private static final LoadingCache<String, List<String>> VERSIONS_CACHE = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(20))
            .build($ -> fetchVersions());

    private NeoFormVersions() {}

    /** All known NeoForm artifact versions, in {@code maven-metadata.xml} document order (oldest first). */
    public static List<String> getAllVersions() {
        return VERSIONS_CACHE.get("versions");
    }

    /**
     * Resolves a requested Minecraft (or explicit pre-release) version string to the newest
     * matching NeoForm artifact version, if any exists.
     *
     * <p>A candidate matches if it equals {@code requestedVersion} exactly, or starts with
     * {@code requestedVersion + "-"} followed by a plain build suffix (see {@link #BUILD_SUFFIX}).
     * This means {@code "1.21.1"} matches {@code "1.21.1-20240808.144430"} but not
     * {@code "1.21.1-rc1-20240808.070105"}, and {@code "26.3"} matches {@code "26.3-1"} but not
     * {@code "26.3-rc-3-1"} — while an explicit request for {@code "26.3-rc-3"} does match
     * {@code "26.3-rc-3-1"}, since at that point only the numeric build counter remains.
     *
     * <p>When multiple builds match, the last one in metadata document order wins: NeoForged
     * appends newly published versions to the end of the {@code <versions>} list (this matches
     * the module's {@code <latest>}/{@code <release>} metadata tags), so document order already
     * reflects publish order and is more robust than trying to parse two different build-suffix
     * formats (plain counters vs. dotted timestamps) into one comparable ordering.
     */
    public static Optional<String> resolve(String requestedVersion, List<String> availableVersions) {
        String prefix = requestedVersion + "-";
        String best = null;
        for (String id : availableVersions) {
            boolean matches;
            if (id.equals(requestedVersion)) {
                matches = true;
            } else if (id.startsWith(prefix)) {
                String suffix = id.substring(prefix.length());
                matches = BUILD_SUFFIX.matcher(suffix).matches();
            } else {
                matches = false;
            }
            if (matches) {
                best = id;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Convenience overload that resolves against the live, cached metadata. */
    public static Optional<String> resolve(String requestedVersion) {
        return resolve(requestedVersion, getAllVersions());
    }

    private static List<String> fetchVersions() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(METADATA_URL))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new RuntimeException("Failed to reach " + METADATA_URL + ": " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while fetching NeoForm metadata", e);
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Failed to fetch NeoForm metadata: HTTP " + response.statusCode());
        }
        try {
            var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new org.xml.sax.InputSource(new java.io.StringReader(response.body())));
            var nodes = doc.getElementsByTagName("version");
            List<String> versions = new ArrayList<>(nodes.getLength());
            for (int i = 0; i < nodes.getLength(); i++) {
                versions.add(nodes.item(i).getTextContent().trim());
            }
            return versions;
        } catch (Exception e) {
            throw new RuntimeException("Failed to parse NeoForm metadata from " + METADATA_URL, e);
        }
    }
}
