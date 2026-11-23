package com.embeddedt.mcdevmcp.modindex;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ModIndexSchemaTest {
    @Test
    void acceptsValidQuery() {
        var problems = ModIndexSchema.validate("""
                { gameVersion(version: "1.21.1", loader: NeoForge) {
                    classDefinitions(first: 5, where: {allOf: [{name: {startsWith: "a/"}}, {mod: {modId: {equals: "x"}}}]}) {
                        pageInfo { endCursor }
                        edges { node { name mod { name } } }
                    }
                } }
                """);
        assertEquals(java.util.List.of(), problems);
    }

    @Test
    void rejectsUnknownField() {
        var problems = ModIndexSchema.validate("{ gameVersions { version nope } }");
        assertEquals(1, problems.size(), problems::toString);
        assertTrue(problems.get(0).contains("nope"), problems::toString);
    }

    @Test
    void rejectsSeveralKeysInOneOfPredicate() {
        var problems = ModIndexSchema.validate("""
                { gameVersion(version: "1.21.1", loader: NeoForge) {
                    mods(first: 1, where: {modId: {equals: "create"}, name: {startsWith: "Create"}}) { count }
                } }
                """);
        assertTrue(problems.stream().anyMatch(p -> p.contains("ModPredicate")), problems::toString);
    }

    @Test
    void rejectsMutations() {
        var problems = ModIndexSchema.validate(
                "mutation { stopIndexingGameVersion(version: \"1.21.1\", loader: NeoForge) }");
        assertTrue(problems.get(0).contains("Only queries"), problems::toString);
    }

    @Test
    void rejectsInternalFields() {
        var problems = ModIndexSchema.validate(
                "{ gameVersion(version: \"1.21.1\", loader: NeoForge) { _modInformation(ids: [1]) { name } } }");
        assertTrue(problems.stream().anyMatch(p -> p.contains("_modInformation")), problems::toString);
    }

    @Test
    void descriptionExamplesAreValid() {
        String examples = ModIndexTools.QUERY_DESCRIPTION.substring(ModIndexTools.QUERY_DESCRIPTION.indexOf("## Examples"));
        var queries = examples.lines().filter(l -> l.startsWith("{ ")).toList();
        assertEquals(5, queries.size(), queries::toString);
        for (String query : queries) {
            assertEquals(java.util.List.of(), ModIndexSchema.validate(query), query);
        }
    }

    @Test
    void anonymousNoteFollowsFirstParagraph() {
        assertEquals(ModIndexTools.QUERY_DESCRIPTION, ModIndexTools.queryDescription(true));
        var paragraphs = ModIndexTools.queryDescription(false).split("\n\n");
        assertTrue(paragraphs[0].startsWith("Run a read-only GraphQL query"), paragraphs[0]);
        assertTrue(paragraphs[1].startsWith("No credentials configured"), paragraphs[1]);
        assertTrue(paragraphs[2].startsWith("Parameters:"), paragraphs[2]);
    }

    @Test
    void descriptionFitsClaudeCodeLimit() {
        int length = ModIndexTools.queryDescription(false).length();
        assertTrue(length <= 4000, () -> "Description is " + length + " characters");
    }

    @Test
    void reportsSyntaxErrors() {
        var problems = ModIndexSchema.validate("{ gameVersions { version ");
        assertEquals(1, problems.size(), problems::toString);
    }
}
