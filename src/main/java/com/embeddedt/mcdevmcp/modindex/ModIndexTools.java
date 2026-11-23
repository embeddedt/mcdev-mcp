package com.embeddedt.mcdevmcp.modindex;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static com.embeddedt.mcdevmcp.utils.ZsonValues.mapList;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;

/**
 * Tools for querying NeoForged's mod index. graphql-java is only reached through {@link ModIndexSchema} from inside
 * the tool handlers, so registering these tools doesn't load it.
 */
public final class ModIndexTools {
    private static final int MAX_OUTPUT_CHARS = 40_000;
    private static final int DEFAULT_SCHEMA_DEPTH = 1;
    private static final int MAX_SCHEMA_DEPTH = 3;

    private static final String ANONYMOUS_NOTE = """
            No credentials configured: 1 request/minute, and calls wait for the next slot. Plan one targeted \
            query; prefer other sources for broad exploration.""";

    // Claude Code shows only the first 4000 characters of a tool description unless it was found via tool search.
    static final String QUERY_DESCRIPTION = """
            Run a read-only GraphQL query against NeoForged's index of CurseForge and Modrinth mods: classes, \
            members, annotations (incl. mixins), cross-mod references, tags, recipes, data maps, data files, \
            metadata. Shows how real mods use an API: who extends a class, calls a method, mixes into a class.

            Parameters: `query`, optional `variables` (object). Queries are validated locally; \
            get_mod_index_schema describes the types.

            ## Basics
            - Root: `gameVersion(version: "1.21.1", loader: NeoForge|Fabric|Forge)`, null if not indexed. \
            Indexed: 1.20.1 Forge; 1.21.1, 26.1.2, 26.2, 26.3 NeoForge and Fabric (`{ gameVersions { version loader } }`).
            - `Class` is a name across all mods (inheritors, methods/fields -> references). `ClassDefinition` is \
            one mod's class (parents, annotations, methods, fields, mod).
            - JVM internal names (`net/minecraft/world/entity/Entity`, `A$B`), method descriptors, `<init>`. \
            Minecraft names are Mojmap on every loader and version.
            - Private and same-mod internals are only partly indexed: a missing reference isn't proof of absence.
            - Predicates are @oneOf (one key per object); combine with allOf/anyOf/noneOf/not/isNull. Strings: \
            equals, isIn, startsWith, matches (regex). JSON: `pathExists: "<PostgreSQL jsonpath>"`.
            - Top-level lists: `first` (default and max 500, so always set it), `after: endCursor`; output turns \
            `edges { node }` into `nodes`. Nested lists take `limit` and have no cursor.

            ## Speed
            Requests time out after 30s with no data. Rerunning won't help; reshape the query.
            - Fast: `class(name)` -> methods/fields by exact name -> `references(limit: 300)`; mods by modId; \
            tagEntries by tag.
            - ~10s: mixin-target search; inheritors of a small hierarchy; one mod's `classes(where: ...)`.
            - Times out for common classes (Block, Item, Entity, ...): `inheritors` (whole tree is built before \
            depth/limit apply), global `anyParent`, `references(order: ...)`. For their direct subclasses, use \
            references to their `<init>` (example 3); owners lacking the class in `parents` merely instantiate it.
            - One slow search per request; use aliases to batch fast lookups only.
            Rate limit: ~1/min anonymous, ~50 per 5 min with credentials; results show what's left.

            ## Examples
            1. Mixins targeting a class (string targets: `$.targets`):
            { gameVersion(version: "1.21.1", loader: NeoForge) { classDefinitions(first: 20, where: {anyAnnotation: \
            {allOf: [{type: {equals: "org/spongepowered/asm/mixin/Mixin"}}, {value: {pathExists: \
            "$.value ? (@ == \\"net/minecraft/world/level/block/BaseFireBlock\\")"}}]}}) { edges { node { name mod { \
            name } methods(limit: 20) { name annotations { type value } } } } } } }
            2. Callers of a method:
            { gameVersion(version: "1.20.1", loader: Forge) { class(name: "net/minecraft/world/level/Level") { \
            methods(where: {name: {equals: "getBlockState"}}) { descriptor references(limit: 50) { owner { name \
            mod { name } } } } } } }
            3. Direct subclasses of a common class:
            { gameVersion(version: "1.20.1", loader: Forge) { class(name: "net/minecraft/world/level/block/Block") \
            { methods(where: {name: {equals: "<init>"}}) { references(limit: 300) { owner { name parents } } } } } }
            4. Subclasses within one mod:
            { gameVersion(version: "1.21.1", loader: NeoForge) { mods(first: 1, where: {modId: {equals: "create"}}) \
            { edges { node { classes(limit: 50, where: {anyParent: {equals: "net/minecraft/world/level/block/Block"}}) \
            { name } } } } } }
            5. Tag contributors:
            { gameVersion(version: "1.21.1", loader: NeoForge) { tagEntries(registry: "minecraft:item", first: 50, \
            where: {tag: {equals: "c:ingots"}}) { edges { node { entry mod { name } } } } } }
            """;

    private static final String SCHEMA_DESCRIPTION = """
            Look up the GraphQL schema of NeoForged's mod index, for writing query_mod_index queries.

            With no arguments, lists every type with a one-line summary. With `types` (comma-separated names, \
            e.g. "ClassDefinition, ModPredicate"), returns their SDL definitions including field documentation, \
            plus the types they reference up to `depth` levels away (default 1, max 3; 0 for only the named \
            types). Reads a bundled copy, so it doesn't count against the rate limit.

            Two kinds of generated boilerplate are left out of the output:
            - The `not`, `anyOf`, `allOf`, `noneOf` and `isNull` fields that every predicate input has.
            - `XConnection` types, which are always `{ pageInfo { hasNextPage hasPreviousPage startCursor \
            endCursor } edges { cursor node: X } count }`.
            """;

    private ModIndexTools() {}

    @SuppressWarnings("rawtypes")
    public record QueryParams(String query, Optional<Map> variables) {}

    public record SchemaParams(Optional<String> types, Optional<Integer> depth) {}

    static String queryDescription(boolean hasCredentials) {
        if (hasCredentials) return QUERY_DESCRIPTION;
        int firstParagraphEnd = QUERY_DESCRIPTION.indexOf("\n\n");
        return QUERY_DESCRIPTION.substring(0, firstParagraphEnd) + "\n\n" + ANONYMOUS_NOTE
                + QUERY_DESCRIPTION.substring(firstParagraphEnd);
    }

    public static ToolDefinition<QueryParams> queryTool() {
        // Reading the variable here rather than through ModIndexClient keeps that class (and its HttpClient)
        // unloaded until the first query.
        String auth = System.getenv(ModIndexClient.AUTH_ENV);
        String description = queryDescription(auth != null && !auth.isBlank());
        return ToolBuilder.tool("query_mod_index", description, QueryParams.class, params -> {
            try {
                return CompletableFuture.completedFuture(query(params));
            } catch (ModIndexException e) {
                return CompletableFuture.completedFuture(ToolCallResult.error(e.getMessage()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return CompletableFuture.failedFuture(e);
            }
        });
    }

    public static ToolDefinition<SchemaParams> schemaTool() {
        return ToolBuilder.tool("get_mod_index_schema", SCHEMA_DESCRIPTION, SchemaParams.class, params -> {
            List<String> types = params.types().stream()
                    .flatMap(t -> Arrays.stream(t.split(",")))
                    .map(String::strip)
                    .filter(t -> !t.isEmpty())
                    .toList();
            int depth = Math.clamp(params.depth().orElse(DEFAULT_SCHEMA_DEPTH), 0, MAX_SCHEMA_DEPTH);
            return CompletableFuture.completedFuture(ToolCallResult.text(ModIndexSchema.describe(types, depth)));
        });
    }

    @SuppressWarnings("unchecked")
    private static ToolCallResult query(QueryParams params) throws InterruptedException {
        List<String> problems = ModIndexSchema.validate(params.query());
        if (!problems.isEmpty()) {
            return ToolCallResult.error("The query doesn't match the mod index schema, so it wasn't sent:\n- "
                    + String.join("\n- ", problems)
                    + "\n\nUse get_mod_index_schema to check the types involved. The check uses a bundled copy of"
                    + " the schema; if the query is definitely right, that copy may be out of date.");
        }

        var response = ModIndexClient.execute(params.query(),
                params.variables().map(v -> (Map<String, ZsonValue>) v));

        List<String> errors = mapList(response.body(), "errors").stream()
                .map(e -> str(e, "message"))
                .toList();
        ZsonValue data = response.body().get("data");
        boolean hasData = data != null && data.value != null;

        StringBuilder sb = new StringBuilder();
        if (!errors.isEmpty()) {
            sb.append("Errors:\n- ").append(String.join("\n- ", errors)).append('\n');
            if (errors.stream().anyMatch(e -> e != null && e.contains("timed out"))) {
                sb.append("Rerunning this query won't help; change its shape. See \"Keeping queries fast\" in the"
                        + " tool description, especially for inheritors, anyParent or ordered references on common"
                        + " classes.\n");
            }
            sb.append('\n');
        }
        if (hasData) {
            String json = new Zson().withIndent("  ").withQuoteKeys(true)
                    .stringify((Map<String, ZsonValue>) reshape(data.value));
            if (json.length() > MAX_OUTPUT_CHARS) {
                sb.append(json, 0, MAX_OUTPUT_CHARS)
                        .append("\n\n[Output truncated after ").append(MAX_OUTPUT_CHARS).append(" of ")
                        .append(json.length()).append(" characters. Select fewer fields or pass a smaller")
                        .append(" `first`/`limit`, then page with `after`.]");
            } else {
                sb.append(json);
            }
        }
        response.remainingRequests().ifPresent(remaining -> sb.append("\n\n[Rate limit: ").append(remaining)
                .append(" requests left, window resets in ").append(response.resetsIn().toSeconds()).append("s]"));

        String text = sb.toString().strip();
        return hasData ? ToolCallResult.text(text) : ToolCallResult.error(text);
    }

    /** Replaces each connection's {@code edges[].node} with a {@code nodes} list, putting {@code pageInfo} first. */
    @SuppressWarnings("unchecked")
    private static Object reshape(Object value) {
        if (value instanceof List<?> list) {
            return list.stream().map(ModIndexTools::reshape).toList();
        }
        if (!(value instanceof Map<?, ?> map)) {
            return value;
        }

        var object = (Map<String, ZsonValue>) map;
        Map<String, ZsonValue> out = new LinkedHashMap<>();
        ZsonValue edges = object.get("edges");
        boolean isConnection = edges != null && edges.value instanceof List<?> list
                && list.stream().allMatch(e -> e instanceof Map<?, ?> m && m.containsKey("node"));
        if (!isConnection) {
            object.forEach((key, v) -> out.put(key, new ZsonValue(reshape(v.value))));
            return out;
        }

        // pageInfo goes first so the cursor survives truncation.
        ZsonValue pageInfo = object.get("pageInfo");
        if (pageInfo != null) {
            out.put("pageInfo", new ZsonValue(reshape(pageInfo.value)));
        }
        object.forEach((key, v) -> {
            if (!key.equals("edges") && !key.equals("pageInfo")) {
                out.put(key, new ZsonValue(reshape(v.value)));
            }
        });
        out.put("nodes", new ZsonValue(((List<?>) edges.value).stream()
                .map(e -> reshape(((Map<String, ZsonValue>) e).get("node").value))
                .toList()));
        return out;
    }
}
