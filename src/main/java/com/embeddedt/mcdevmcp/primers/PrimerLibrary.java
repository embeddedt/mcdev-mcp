package com.embeddedt.mcdevmcp.primers;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;

/**
 * Loads the Minecraft mod-migration primers bundled under {@code /primers/} on the classpath.
 *
 * <p>Primers are vendored from the neoforged/.github repo at a pinned ref by the {@code updatePrimers}
 * Gradle task. The vanilla and mod-loader documents for a version are merged into a single
 * {@code primers/<version>.md}, and a {@code primers/index.tsv} is emitted enumerating them. The index
 * is required because a jar classpath cannot be listed directory-style at runtime.
 *
 * <p>This abstracts the primer repo's layout entirely — callers address a primer only by its version.
 */
public final class PrimerLibrary {
    private PrimerLibrary() {}

    /** A single migration primer (vanilla changes plus any merged loader changes). */
    public record Primer(String version, String resourcePath, String title) {}

    private static final String INDEX_RESOURCE = "/primers/index.tsv";

    private static volatile List<Primer> cachedIndex;
    private static final ConcurrentMap<String, List<String>> LINE_CACHE = new ConcurrentHashMap<>();

    /** All bundled primers, in index order (roughly oldest to newest). */
    public static List<Primer> list() {
        List<Primer> local = cachedIndex;
        if (local == null) {
            synchronized (PrimerLibrary.class) {
                local = cachedIndex;
                if (local == null) {
                    local = loadIndex();
                    cachedIndex = local;
                }
            }
        }
        return local;
    }

    /** Finds a primer by version id (case-insensitive exact match). */
    public static Optional<Primer> find(String version) {
        if (version == null) {
            return Optional.empty();
        }
        String needle = version.trim();
        return list().stream().filter(p -> p.version().equalsIgnoreCase(needle)).findFirst();
    }

    /** The primer's content as lines (index {@code i} is display line {@code i + 1}). Cached per resource. */
    public static List<String> lines(Primer primer) {
        return LINE_CACHE.computeIfAbsent(primer.resourcePath(), path -> {
            String content = readResource("/" + path);
            String[] raw = content.split("\n", -1);
            List<String> out = new ArrayList<>(raw.length);
            for (String line : raw) {
                out.add(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
            }
            // Drop the single trailing empty element produced by a final newline so line numbers match the file.
            if (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
                out.remove(out.size() - 1);
            }
            return List.copyOf(out);
        });
    }

    /**
     * The ATX-heading level of a markdown line (number of leading {@code '#'}), or 0 if the line is not
     * a heading. A run of {@code '#'} must be followed by a space to count — this deliberately excludes
     * lines like {@code #version 150} or {@code #moj_import ...} that appear inside shader code fences.
     */
    public static int headingLevel(String line) {
        int n = 0;
        while (n < line.length() && line.charAt(n) == '#') {
            n++;
        }
        if (n == 0 || n >= line.length() || line.charAt(n) != ' ') {
            return 0;
        }
        return n;
    }

    /** The text of a heading line with its leading {@code '#'} markers stripped. */
    public static String headingText(String line) {
        return line.replaceFirst("^#+\\s*", "").trim();
    }

    /**
     * A compact display label for a primer: the version id (the value to pass to {@code read_primer})
     * plus the version it migrates from, e.g. {@code "1.21.2 (from 1.21.1)"}. Falls back to the bare
     * version id if the source can't be derived from the title. Used everywhere a primer is named to a
     * user, so the id is always unambiguous without repeating boilerplate like "Mod Migration Primer".
     */
    public static String label(Primer primer) {
        String source = migrationSource(primer.title());
        return source == null ? primer.version() : primer.version() + " (from " + source + ")";
    }

    /** The "migrating from" version parsed out of a primer title like "Minecraft 1.21.1 -> 1.21.2 ...". */
    private static String migrationSource(String title) {
        int arrow = title.indexOf("->");
        if (arrow < 0) {
            return null;
        }
        String before = title.substring(0, arrow).strip();
        if (before.startsWith("Minecraft ")) {
            before = before.substring("Minecraft ".length()).strip();
        }
        if (before.isEmpty()) {
            return null;
        }
        int lastSpace = before.lastIndexOf(' ');
        return lastSpace >= 0 ? before.substring(lastSpace + 1) : before;
    }

    /**
     * A user-facing message listing the available primer versions, for when a requested {@code version}
     * didn't resolve to a bundled primer. Shared by the search/read tools as their "not found" guidance.
     */
    public static String unknownVersionMessage(String version) {
        StringBuilder sb = new StringBuilder();
        if (version == null || version.isBlank()) {
            sb.append("No version given. Available primer versions:\n");
        } else {
            sb.append("No primer for version \"").append(version.trim()).append("\". Available versions:\n");
        }
        for (Primer p : list()) {
            sb.append("  ").append(label(p)).append('\n');
        }
        return sb.toString();
    }

    /**
     * A "Available primer versions: ..." suffix for tool descriptions, kept accurate to whatever ref is
     * vendored. Returns an empty string if the index is not bundled (so tool construction never fails).
     */
    public static String availableVersionsSuffix() {
        try {
            List<Primer> primers = list();
            if (primers.isEmpty()) {
                return "";
            }
            String joined = primers.stream().map(Primer::version).collect(Collectors.joining(", "));
            return "\n\nAvailable primer versions: " + joined + ".";
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static List<Primer> loadIndex() {
        String content = readResource(INDEX_RESOURCE);
        List<Primer> primers = new ArrayList<>();
        for (String line : content.split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            String[] parts = line.split("\t", 3);
            if (parts.length < 2) {
                continue;
            }
            String version = parts[0];
            String path = parts[1];
            String title = parts.length >= 3 ? parts[2] : version;
            primers.add(new Primer(version, path, title));
        }
        return List.copyOf(primers);
    }

    private static String readResource(String resource) {
        try (InputStream stream = PrimerLibrary.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException("Bundled primer resource missing: " + resource
                        + " (run `./gradlew updatePrimers` to vendor primers)");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read primer resource: " + resource, e);
        }
    }
}
