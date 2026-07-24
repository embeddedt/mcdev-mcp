package com.embeddedt.mcdevmcp.primers;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class ReadPrimerTool {

    private static final String BASE_DESCRIPTION = """
            Read a bundled Minecraft mod-migration primer for a given version (the vanilla changes plus
            any mod-loader/Forge changes, merged into one document). Use search_primers first to find
            the relevant version and line number.

            Primers range from a few lines to several thousand. Behaviour:
            - With startLine/endLine (both 1-based, inclusive): returns just that line range.
            - Without a range on a short primer: returns the whole document.
            - Without a range on a long primer: returns a section outline (headings with their line
              numbers) -- call again with a startLine/endLine range to read a section.

            All returned content is prefixed with 1-based line numbers that line up with search_primers
            results.""";

    private static final int WHOLE_FILE_THRESHOLD = 150;

    public record Params(
            String version,
            Optional<Integer> startLine,
            Optional<Integer> endLine
    ) {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("read_primer", BASE_DESCRIPTION + PrimerLibrary.availableVersionsSuffix(),
                Params.class, params -> {
            String version = params.version().trim();
            Optional<PrimerLibrary.Primer> found = PrimerLibrary.find(version);
            if (found.isEmpty()) {
                return CompletableFuture.completedFuture(
                        ToolCallResult.text(PrimerLibrary.unknownVersionMessage(version)));
            }
            PrimerLibrary.Primer primer = found.get();
            List<String> lines = PrimerLibrary.lines(primer);
            int size = lines.size();

            boolean hasRange = params.startLine().isPresent() || params.endLine().isPresent();
            String output;
            if (size == 0) {
                output = header(primer, "empty") + "(this primer has no content)";
            } else if (hasRange) {
                int start = Math.clamp(params.startLine().orElse(1), 1, Math.max(1, size));
                int end = Math.clamp(params.endLine().orElse(size), start, size);
                output = header(primer, "lines " + start + "-" + end + " of " + size) + numbered(lines, start, end);
            } else if (size <= WHOLE_FILE_THRESHOLD) {
                output = header(primer, size + " lines") + numbered(lines, 1, size);
            } else {
                output = outline(primer, lines);
            }
            return CompletableFuture.completedFuture(ToolCallResult.text(output));
        });
    }

    private static String header(PrimerLibrary.Primer primer, String detail) {
        return "# " + primer.version() + " — " + primer.title() + " (" + detail + ")\n\n";
    }

    private static String numbered(List<String> lines, int start, int end) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i <= end; i++) {
            sb.append(String.format("%6d  %s\n", i, lines.get(i - 1)));
        }
        return sb.toString();
    }

    private static String outline(PrimerLibrary.Primer primer, List<String> lines) {
        StringBuilder sb = new StringBuilder();
        sb.append(header(primer,
                lines.size() + " lines — outline; call again with startLine/endLine to read a section"));
        for (int i = 0; i < lines.size(); i++) {
            int level = PrimerLibrary.headingLevel(lines.get(i));
            if (level < 1 || level > 3) {
                continue;
            }
            sb.append(String.format("%6d  ", i + 1));
            sb.append("  ".repeat(level - 1)).append(PrimerLibrary.headingText(lines.get(i))).append('\n');
        }
        return sb.toString();
    }
}
