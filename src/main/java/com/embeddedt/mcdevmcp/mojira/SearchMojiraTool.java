package com.embeddedt.mcdevmcp.mojira;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class SearchMojiraTool {

    private static final String DESCRIPTION = """
            Search the Mojira mirror at mojira.dev for Minecraft bug tracker issues, optionally
            narrowed by text query, project, status, and resolution, and sorted by a given field.
            Useful for checking whether a bug you've observed is a known vanilla issue before
            debugging your own mod for it.

            Returns matching issue keys, summaries, and status. Use get_mojira_issue to fetch full
            details (description, versions, comments count, etc.) for a specific result.
            """;

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 25;
    private static final int MIN_QUERY_LENGTH = 3;

    public record Params(
            Optional<String> query,
            Optional<MojiraProject> project,
            Optional<MojiraStatus> status,
            Optional<MojiraResolution> resolution,
            Optional<MojiraSort> sort,
            Optional<Integer> limit
    ) {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("search_mojira", DESCRIPTION, Params.class, params -> {
            String query = params.query().map(String::trim).orElse("");
            if (!query.isEmpty() && query.length() < MIN_QUERY_LENGTH) {
                throw new IllegalArgumentException("query must be at least " + MIN_QUERY_LENGTH + " characters");
            }
            int limit = params.limit().filter(l -> l != 0).orElse(DEFAULT_LIMIT);
            limit = Math.clamp(limit, 1, MAX_LIMIT);

            Document page = MojiraClient.getSearchPage(query, params.project().orElse(null), params.status().orElse(null),
                    params.resolution().orElse(null), params.sort().orElse(null));
            return CompletableFuture.completedFuture(ToolCallResult.text(format(page, limit)));
        });
    }

    private static String format(Document page, int limit) {
        Elements rows = page.select("table.issue-table tbody tr");
        if (rows.isEmpty()) {
            return "No matching issues found.";
        }

        String countLabel = page.select(".issue-count").text();
        StringBuilder sb = new StringBuilder();
        if (!countLabel.isBlank()) {
            sb.append(countLabel).append(" total match; showing up to ").append(limit).append(":\n\n");
        }

        int shown = 0;
        for (Element row : rows) {
            if (shown >= limit) break;

            String key = row.select("a.issue-table-key").text();
            if (key.isBlank()) continue;

            String summary = row.select(".issue-table-summary").attr("title");
            if (summary.isBlank()) summary = row.select(".issue-table-summary").text();

            String status = row.select(".status-badge").text();

            Elements users = row.select("a.issue-table-user");
            String reporter = users.size() > 0 ? users.get(0).text() : "";
            String assignee = users.size() > 1 ? users.get(1).text() : "";

            String created = row.select("time").attr("datetime");

            sb.append(key).append(" [").append(status).append("] ").append(summary);
            List<String> extras = new ArrayList<>();
            if (!reporter.isBlank()) extras.add("reporter: " + reporter);
            if (!assignee.isBlank()) extras.add("assignee: " + assignee);
            if (!extras.isEmpty()) {
                sb.append(" (").append(String.join(", ", extras)).append(")");
            }
            if (!created.isBlank()) sb.append(" created ").append(created);
            sb.append('\n');

            shown++;
        }
        return sb.toString();
    }
}
