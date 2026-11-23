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
            Running without credentials: the server allows only 1 request per minute, and a call waits for the \
            next slot. Plan one well-targeted query, and prefer other sources for broad exploration.""";

    static final String QUERY_DESCRIPTION = """
            Run a read-only GraphQL query against NeoForged's mod index: the classes, methods, fields, \
            annotations (including mixins), cross-mod references, tags, recipes, data maps, data files, enum \
            extensions and metadata of the mods published on CurseForge and Modrinth. Use it to see how real \
            mods use an API: who extends a class, calls a method, mixes into a class, adds to a tag, and so on.

            Parameters: `query` (GraphQL document) and optional `variables` (JSON object). The query is checked \
            against a bundled copy of the schema before being sent; use get_mod_index_schema to look up types.

            ## Structure
            - Everything is scoped to a game version: `gameVersion(version: "1.21.1", loader: NeoForge)` \
            (loader: NeoForge, Fabric or Forge). It returns null for versions that aren't indexed. At the time of \
            writing: 1.20.1 Forge; 1.21.1, 26.1.2, 26.2 and 26.3 for both NeoForge and Fabric. List them with \
            `{ gameVersions { version loader } }`.
            - GameVersion fields: mods, modsById, class(name), classes, classDefinitions, methodDefinitions, \
            recipes, tagEntries(registry), dataMaps(registry), dataFiles(location), enumExtensions.
            - `Class` is a class name across all mods (inheritors; methods/fields with their references). \
            `ClassDefinition` is one mod's concrete class (parents, annotations, methods, fields, \
            referencedMethods/referencedFields, mod).

            ## Names
            - Classes use JVM internal names: `net/minecraft/world/entity/Entity`, `Outer$Inner`. Methods have \
            a name and JVM descriptor, e.g. `(Lnet/minecraft/world/level/Level;)V`; constructors are `<init>`.
            - Minecraft names are Mojang mappings on every loader and version (SRG and intermediary are remapped).
            - Only API-relevant members and references are indexed (e.g. private un-annotated members and \
            references to a mod's own private/static members are skipped), so a missing reference isn't proof \
            of absence.

            ## Filters (`where:`)
            - Every predicate input is @oneOf: exactly one key per object. Combine conditions with \
            `allOf: [...]`, `anyOf`, `noneOf`, `not`, or test `isNull`; these exist on every predicate type.
            - StringPredicate: equals, isIn, startsWith, matches (regex), length.
            - JSONPredicate: `pathExists: "<PostgreSQL SQL/JSON path>"`, e.g. \
            `"$.value ? (@ == \\"net/minecraft/world/entity/LivingEntity\\")"`, or \
            `extract: {path: "...", as: {string: {startsWith: "..."}}}`.

            ## Pagination and output
            - Top-level lists are connections: `first: n` (max 500, which is also the default, so always pass a \
            small `first`), `after: <endCursor>`. Select `pageInfo { hasNextPage endCursor }` to page.
            - The output flattens `edges { node { ... } }` into `nodes: [...]`; long output is truncated.
            - Nested lists (methods, references, inheritors, ...) take `limit` instead.

            ## Keeping queries fast
            The server gives each request 30s, then answers "Execution timed out" with no data. Rerunning the \
            same query won't help; change its shape. Typical costs:
            - Under a second: `class(name)` -> `methods`/`fields` filtered by exact name -> \
            `references(limit: up to a few hundred)`; `mods` by `modId`; `tagEntries` by `tag`.
            - Several seconds: mixin-target searches (example below, ~10s); `inheritors` of a class with a \
            small hierarchy; filters scoped to one mod through `mods(...) { classes(where: ...) }`.
            - Times out on common classes (Block, Item, Entity, BlockEntity, Screen, ...): `inheritors` (the whole \
            subclass tree is computed before `depth`/`limit` apply); `classDefinitions(where: {anyParent: ...})` \
            across all mods; `references(order: ...)` on heavily used members (sorting reads every reference).
            For common classes, use these instead:
            - Direct subclasses: references to the class's constructors, `methods(where: {name: {equals: \
            "<init>"}}) { references(limit: 300) { owner { name parents mod { name } } } }`. Every direct \
            subclass calls one via super(...); owners that merely instantiate the class lack it in `parents`. \
            References within a single mod are only partly indexed, so for a mod's own class hierarchy use the \
            mod-scoped form.
            - Within specific mods: `mods(first: 1, where: {modId: {equals: "create"}}) { edges { node { \
            classes(limit: 50, where: {anyParent: {equals: "net/minecraft/world/level/block/Block"}}) { name } } } }`.
            - Nested lists have no cursor: raise `limit` rather than paging.
            Keep at most one search of several seconds per request; use aliases to batch only sub-second lookups.

            Rate limited: about 1 request/minute anonymously, about 50 per 5 minutes with credentials. Each \
            result ends with the remaining budget.

            ## Examples
            Mixins targeting a class, with their injectors (string-form targets live in `$.targets`):
            { gameVersion(version: "1.21.1", loader: NeoForge) { classDefinitions(first: 20, where: \
            {anyAnnotation: {allOf: [{type: {equals: "org/spongepowered/asm/mixin/Mixin"}}, {value: {pathExists: \
            "$.value ? (@ == \\"net/minecraft/world/level/block/BaseFireBlock\\")"}}]}}) { pageInfo { hasNextPage \
            endCursor } edges { node { name mod { name modIds } methods(limit: 20) { name annotations { type \
            value } } } } } } }

            Callers of a method:
            { gameVersion(version: "1.20.1", loader: Forge) { class(name: \
            "net/minecraft/world/level/block/BaseFireBlock") { methods(where: {name: {equals: "canBePlacedAt"}}) \
            { descriptor references(limit: 20) { referenceCount owner { name mod { name } } } } } } }

            Subclasses of a class with a small hierarchy (for common classes, see "Keeping queries fast"):
            { gameVersion(version: "1.21.1", loader: Fabric) { class(name: \
            "net/minecraft/world/level/block/BaseFireBlock") { inheritors(limit: 20, where: {depth: {equals: 1}}) \
            { name definitions { mod { name } } } } } }

            Tag contributors:
            { gameVersion(version: "1.21.1", loader: NeoForge) { tagEntries(registry: "minecraft:item", where: \
            {tag: {equals: "c:ingots"}}, first: 50) { edges { node { entry mod { name } } } } } }

            A mod by mod ID, with its metadata file as JSON:
            { gameVersion(version: "1.21.1", loader: Fabric) { mods(first: 5, where: {modId: {equals: "sodium"}}) \
            { edges { node { id name version modIds curseforgeProjectId modrinthProjectId metadata } } } } }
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
