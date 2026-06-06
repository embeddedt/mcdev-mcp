package com.embeddedt.mcdevmcp.linkie;

import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mappings.SearchMappingsTool;
import com.embeddedt.mcdevmcp.tool.AbstractToolTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class SearchMappingsToolTest extends AbstractToolTest<SearchMappingsTool.Params> {
    @Override
    protected ToolDefinition<SearchMappingsTool.Params> getToolDefinition() {
        return SearchMappingsTool.tool();
    }

    @Test
    void testMojmapIntermediaryLookup() {
        var result = execute(Map.of(
                "source", "INTERMEDIARY",
                "target", "MOJANG_OFFICIAL",
                "version", "1.20.1",
                "query", "field_9226",
                "exact", true
        ));
        assertTrue(result.toString().contains("skyDarken"));
    }

    @Test
    void testMojmapSrgLookup() {
        var result = execute(Map.of(
                "source", "SRG",
                "target", "MOJANG_OFFICIAL",
                "version", "1.20.1",
                "query", "f_46425_",
                "exact", true
        ));
        assertTrue(result.toString().contains("skyDarken"));
    }

    @Test
    void testIntermediarySrgLookup() {
        var result = execute(Map.of(
                "source", "SRG",
                "target", "INTERMEDIARY",
                "version", "1.20.1",
                "query", "f_46425_",
                "exact", true
        ));
        assertTrue(result.toString().contains("field_9226"));
    }
}
