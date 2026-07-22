package com.embeddedt.mcdevmcp.mojira;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import dev.nolij.zson.ZsonValue;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static com.embeddedt.mcdevmcp.utils.ZsonValues.num;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.strList;

public class GetMojiraIssueTool {

    private static final int DEFAULT_COMMENT_LIMIT = 10;
    private static final int MAX_COMMENT_LIMIT = 30;

    private static final String DESCRIPTION = """
            Fetch full details for a single Mojira issue by key (e.g. "MC-297990"), via the public
            mojira.dev mirror of the official Minecraft bug tracker. Returns summary, status,
            resolution, affected/fix versions, priority, reporter/assignee, dates, and description.

            Comments are not included by default (threads can be very long) - the response will note
            how many comments exist if there are any. Set includeComments to fetch them, and use
            commentLimit/commentOffset to page through large threads instead of dumping all of them
            at once.

            Use search_mojira first if you don't already know the exact issue key.
            """;

    public record Params(
            String key,
            Optional<Boolean> includeComments,
            Optional<Integer> commentLimit,
            Optional<Integer> commentOffset
    ) {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("get_mojira_issue", DESCRIPTION, Params.class, params -> {
            String key = params.key().trim().toUpperCase();
            Map<String, ZsonValue> issue = MojiraClient.getIssueJson(key);
            StringBuilder sb = new StringBuilder(format(issue));

            // Comment count isn't exposed by the JSON API, so the issue page has to be fetched
            // regardless of includeComments just to know whether any comments exist.
            Elements comments = MojiraClient.getIssuePage(key).select("div.comment");

            if (params.includeComments().orElse(false)) {
                int limit = params.commentLimit().filter(l -> l != 0).orElse(DEFAULT_COMMENT_LIMIT);
                limit = Math.clamp(limit, 1, MAX_COMMENT_LIMIT);
                int offset = Math.max(0, params.commentOffset().orElse(0));

                sb.append('\n').append(formatComments(comments, offset, limit));
            } else if (!comments.isEmpty()) {
                sb.append('\n').append("Comments: ").append(comments.size())
                        .append(" (not shown; pass includeComments=true to fetch them)\n");
            }

            return CompletableFuture.completedFuture(ToolCallResult.text(sb.toString()));
        });
    }

    private static String formatComments(Elements comments, int offset, int limit) {
        int total = comments.size();
        if (total == 0) {
            return "Comments: none.\n";
        }
        if (offset >= total) {
            return "Comments (" + total + " total): commentOffset " + offset + " is past the end.\n";
        }

        int end = Math.min(offset + limit, total);
        StringBuilder sb = new StringBuilder("Comments (")
                .append(total).append(" total, showing ").append(offset + 1).append('-').append(end).append("):\n");
        for (Element comment : comments.subList(offset, end)) {
            String author = comment.select(".comment-author").text();
            String date = comment.select("time").attr("datetime");
            String body = comment.select(".comment-body").text();
            sb.append('[').append(date).append("] ").append(author).append(": ").append(body).append('\n');
        }
        if (end < total) {
            sb.append("... ").append(total - end).append(" more; pass commentOffset=").append(end).append(" to continue.\n");
        }
        return sb.toString();
    }

    private static String format(Map<String, ZsonValue> issue) {
        StringBuilder sb = new StringBuilder();
        sb.append(str(issue, "key")).append(": ").append(str(issue, "summary")).append('\n');
        sb.append("Status: ").append(str(issue, "status"))
                .append(" (").append(str(issue, "confirmation_status")).append(")\n");
        sb.append("Resolution: ").append(str(issue, "resolution")).append('\n');
        appendIfPresent(sb, "Mojang priority", str(issue, "mojang_priority"));
        appendIfPresent(sb, "Area", str(issue, "area"));
        appendIfPresent(sb, "Platform", str(issue, "platform"));
        appendIfPresent(sb, "OS version", str(issue, "os_version"));
        appendIfPresent(sb, "Realms platform", str(issue, "realms_platform"));
        appendIfPresent(sb, "ADO", str(issue, "ado"));
        appendIfPresent(sb, "Reporter", str(issue, "reporter_name"));
        appendIfPresent(sb, "Assignee", str(issue, "assignee_name"));
        appendIfPresent(sb, "Affected versions", String.join(", ", strList(issue, "affected_versions")));
        appendIfPresent(sb, "Fix versions", String.join(", ", strList(issue, "fix_versions")));
        appendIfPresent(sb, "Category", String.join(", ", strList(issue, "category")));
        appendIfPresent(sb, "Components", String.join(", ", strList(issue, "components")));
        appendIfPresent(sb, "Labels", String.join(", ", strList(issue, "labels")));
        sb.append("Votes: ").append(num(issue, "votes")).append('\n');
        appendIfPresent(sb, "Created", str(issue, "created_date"));
        appendIfPresent(sb, "Updated", str(issue, "updated_date"));
        appendIfPresent(sb, "Resolved", str(issue, "resolved_date"));
        String description = AdfText.extractPlainText(str(issue, "description"));
        if (!description.isBlank()) {
            sb.append("\nDescription:\n").append(description).append('\n');
        }
        String environment = AdfText.extractPlainText(str(issue, "environment"));
        if (!environment.isBlank()) {
            sb.append("\nEnvironment:\n").append(environment).append('\n');
        }
        return sb.toString();
    }

    private static void appendIfPresent(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(label).append(": ").append(value).append('\n');
        }
    }
}
