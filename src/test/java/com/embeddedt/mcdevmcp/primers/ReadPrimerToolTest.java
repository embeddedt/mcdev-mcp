package com.embeddedt.mcdevmcp.primers;

import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.tool.AbstractToolTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

// NOTE: these assertions are coupled to the primer content vendored by `updatePrimers`. Bumping
// `primer_commit_ref` may require updating the expected strings below.
public class ReadPrimerToolTest extends AbstractToolTest<ReadPrimerTool.Params> {
    @Override
    protected ToolDefinition<ReadPrimerTool.Params> getToolDefinition() {
        return ReadPrimerTool.tool();
    }

    @Test
    void rangeReturnsNumberedLines() {
        var result = execute(Map.of(
                "version", "1.21.5",
                "startLine", 1,
                "endLine", 1
        )).toString();
        assertTrue(result.contains("Minecraft 1.21.4 -> 1.21.5"), result);
        assertTrue(result.contains("     1  "), result);
    }

    @Test
    void largePrimerWithoutRangeReturnsOutline() {
        var result = execute(Map.of("version", "26.1")).toString();
        assertTrue(result.contains("outline"), result);
        // A known section heading of the 26.1 primer should appear in the outline.
        assertTrue(result.contains("Loot Type Unrolling"), result);
    }

    @Test
    void unknownVersionListsAvailable() {
        var result = execute(Map.of("version", "9.9.9")).toString();
        assertTrue(result.contains("No primer for version"), result);
        assertTrue(result.contains("Available versions"), result);
    }
}
