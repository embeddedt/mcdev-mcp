package com.embeddedt.mcdevmcp.primers;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class SearchPrimersTool {

    private static final String BASE_DESCRIPTION = """
            Full-text search across the bundled Minecraft mod-migration primers (one document per
            Minecraft version, covering the vanilla changes plus any mod-loader/Forge changes). Use
            this to find where a class, method, field, or concept is discussed when migrating a mod
            between versions -- e.g. "BlockEntity removal", "getShapeForEachState", "data component".

            Matching is case-insensitive substring matching. Each hit reports the primer version, the
            1-based line number, the nearest section heading, and the matching line. Feed the version
            and line number into read_primer to read the surrounding section.

            Optionally restrict the search to a single version. Returns the most relevant hits up to a
            limit.""";

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 50;
    private static final int MIN_QUERY_LENGTH = 3;

    public record Params(
            String query,
            Optional<String> version,
            Optional<Integer> limit
    ) {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("search_primers", BASE_DESCRIPTION + PrimerLibrary.availableVersionsSuffix(),
                Params.class, params -> {
            String query = params.query().trim();
            if (query.length() < MIN_QUERY_LENGTH) {
                throw new IllegalArgumentException("query must be at least " + MIN_QUERY_LENGTH + " characters");
            }
            int limit = Math.clamp(params.limit().filter(l -> l != 0).orElse(DEFAULT_LIMIT), 1, MAX_LIMIT);

            List<PrimerLibrary.Primer> primers;
            if (params.version().isPresent()) {
                Optional<PrimerLibrary.Primer> found = PrimerLibrary.find(params.version().get());
                if (found.isEmpty()) {
                    return CompletableFuture.completedFuture(
                            ToolCallResult.text(PrimerLibrary.unknownVersionMessage(params.version().get())));
                }
                primers = List.of(found.get());
            } else {
                primers = PrimerLibrary.list();
            }

            return CompletableFuture.completedFuture(ToolCallResult.text(search(query, primers, limit)));
        });
    }

    private static String search(String query, List<PrimerLibrary.Primer> primers, int limit) {
        String needle = query.toLowerCase(Locale.ROOT);
        StringBuilder body = new StringBuilder();
        int shown = 0;
        int total = 0;

        for (PrimerLibrary.Primer primer : primers) {
            List<String> lines = PrimerLibrary.lines(primer);
            StringBuilder group = new StringBuilder();
            for (int i = 0; i < lines.size(); i++) {
                if (!lines.get(i).toLowerCase(Locale.ROOT).contains(needle)) {
                    continue;
                }
                total++;
                if (shown >= limit) {
                    continue;
                }
                String heading = nearestHeading(lines, i);
                group.append("  L").append(i + 1);
                if (heading != null) {
                    group.append(" · ").append(heading);
                }
                group.append('\n');
                group.append("      ").append(lines.get(i).trim()).append('\n');
                shown++;
            }
            if (group.length() > 0) {
                body.append("\n## ").append(primer.version()).append(" — ").append(primer.title()).append('\n');
                body.append(group);
            }
        }

        if (total == 0) {
            return "No matches for \"" + query + "\".";
        }
        StringBuilder header = new StringBuilder();
        header.append(total).append(total == 1 ? " match" : " matches").append(" for \"").append(query).append("\"");
        if (total > shown) {
            header.append(" (showing first ").append(shown)
                    .append("; narrow with a version filter or a more specific query)");
        }
        header.append('\n');
        return header.append(body).toString();
    }

    private static String nearestHeading(List<String> lines, int index) {
        for (int i = index; i >= 0; i--) {
            if (PrimerLibrary.headingLevel(lines.get(i)) > 0) {
                return PrimerLibrary.headingText(lines.get(i));
            }
        }
        return null;
    }
}
