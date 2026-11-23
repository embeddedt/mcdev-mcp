package com.embeddedt.mcdevmcp.modindex;

import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.tool.AbstractToolTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GetModIndexSchemaToolTest extends AbstractToolTest<ModIndexTools.SchemaParams> {
    @Override
    protected ToolDefinition<ModIndexTools.SchemaParams> getToolDefinition() {
        return ModIndexTools.schemaTool();
    }

    @Test
    void indexListsTypesWithoutPlumbingOrInternals() {
        var result = execute(Map.of()).toString();
        assertTrue(result.contains("  ClassDefinition - A concrete definition of a class"), result);
        assertTrue(result.contains("  ModPredicate"), result);
        assertFalse(result.contains("ClassDefinitionConnection"), result);
        assertFalse(result.contains("Mutation"), result);
        assertFalse(result.contains("IntPlatformInformation"), result);
    }

    @Test
    void depthZeroPrintsOnlyTheNamedType() {
        var result = execute(Map.of("types", "classdefinitionpredicate", "depth", 0)).toString();
        assertTrue(result.startsWith("\"Used to filter class definitions"), result);
        assertTrue(result.contains("input ClassDefinitionPredicate @oneOf"), result);
        assertTrue(result.contains("anyAnnotation: AnnotationPredicate"), result);
        assertFalse(result.contains("allOf"), result);
        assertFalse(result.contains("input ModPredicate"), result);
    }

    @Test
    void depthOneFollowsReferencesThroughConnections() {
        var result = execute(Map.of("types", "GameVersion", "depth", 1)).toString();
        assertTrue(result.contains("type GameVersion"), result);
        assertFalse(result.contains("_modInformation"), result);
        // classDefinitions returns ClassDefinitionConnection, which resolves to ClassDefinition.
        assertTrue(result.contains("type ClassDefinition "), result);
        assertTrue(result.contains("input ClassDefinitionPredicate"), result);
        assertFalse(result.contains("type ClassDefinitionConnection"), result);
    }

    @Test
    void unknownTypesAreReported() {
        var result = execute(Map.of("types", "Mod, NoSuchType", "depth", 0)).toString();
        assertTrue(result.contains("Unknown types: NoSuchType"), result);
        assertTrue(result.contains("type Mod "), result);
    }
}
