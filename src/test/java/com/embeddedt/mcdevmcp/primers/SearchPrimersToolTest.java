package com.embeddedt.mcdevmcp.primers;

import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.tool.AbstractToolTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// NOTE: these assertions are coupled to the primer content vendored by `updatePrimers`. Bumping
// `primer_commit_ref` may require updating the expected strings below.
public class SearchPrimersToolTest extends AbstractToolTest<SearchPrimersTool.Params> {
    @Override
    protected ToolDefinition<SearchPrimersTool.Params> getToolDefinition() {
        return SearchPrimersTool.tool();
    }

    @Test
    void findsHitWithVersionLineAndHeading() {
        var result = execute(Map.of("query", "preRemoveSideEffects")).toString();
        assertTrue(result.contains("1.21.5"), result);
        assertTrue(result.contains("L"), result);
        // The nearest heading of that match in the 1.21.5 primer.
        assertTrue(result.contains("Removal of Block Entities"), result);
    }

    @Test
    void versionFilterRestrictsResults() {
        var result = execute(Map.of(
                "query", "preRemoveSideEffects",
                "version", "1.21.5"
        )).toString();
        assertTrue(result.contains("1.21.5"), result);
    }

    @Test
    void shaderDirectivesAreNotTreatedAsHeadings() {
        // `#version 150` / `#moj_import ...` inside a shader code fence are not markdown headings.
        // A hit inside that block must attribute to the real section, not the shader directive.
        var result = execute(Map.of(
                "query", "ModelViewMat",
                "version", "1.21.2"
        )).toString();
        assertTrue(result.contains("Shader Programs"), result);
        assertFalse(result.contains("moj_import"), result);
    }

    @Test
    void noMatchesReportsCleanly() {
        var result = execute(Map.of("query", "zzzznotarealtokenzzz")).toString();
        assertTrue(result.contains("No matches"), result);
    }
}
