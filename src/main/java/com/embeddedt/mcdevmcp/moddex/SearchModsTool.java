package com.embeddedt.mcdevmcp.moddex;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import dev.nolij.zson.ZsonValue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static com.embeddedt.mcdevmcp.moddex.ModDexFormat.number;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.map;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.mapList;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;

public final class SearchModsTool {
    private static final String DESCRIPTION = """
            Search the ModDex catalog of CurseForge and Modrinth mods. Useful for finding mods that already do \
            something, libraries to depend on, or a known mod's project pages.

            Parameters (all optional): `query` (full-text, 3-200 characters), `type` (`mod` by default, or \
            `modpack` to search modpacks instead), `minecraftVersion` (exact, e.g. \
            "1.21.1"), `loader`, `environment`, `hasSource` (only mods that link their source code), `sort`, \
            `limit` (default 10, max 20) and `page`.

            Each result lists the summary, downloads, how many projects depend on it, last update, loaders, \
            Minecraft versions and CurseForge/Modrinth pages. Pass a result's CurseForge or Modrinth project ID \
            to get_mod_project_info for its authors, license, source repository, latest release and description. \
            The same IDs match `curseforgeProjectId` and `modrinthProjectId` in query_mod_index, for looking at \
            a result's code.

            Relevance ranking (the default with `query`) ignores popularity, so a mod with a few hundred \
            downloads can outrank the one everybody uses. To find the established choice, sort by `downloads`, \
            or by `dependents` for libraries.
            """;

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 20;
    private static final int MAX_LISTED_VERSIONS = 6;

    public enum Loader {
        FORGE, NEOFORGE, FABRIC, QUILT;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum Environment {
        CLIENT_ONLY, SERVER_ONLY, CLIENT_AND_SERVER, EITHER_SIDE, CLIENT_REQUIRED_SERVER_OPTIONAL,
        SERVER_REQUIRED_CLIENT_OPTIONAL;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    public enum Sort {
        RELEVANCE("relevance"),
        DOWNLOADS("downloads_count"),
        DEPENDENTS("dependents_count"),
        UPDATED("last_updated_at");

        private final String queryValue;

        Sort(String queryValue) {
            this.queryValue = queryValue;
        }

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Params(
            Optional<String> query,
            Optional<ProjectType> type,
            Optional<String> minecraftVersion,
            Optional<Loader> loader,
            Optional<Environment> environment,
            Optional<Boolean> hasSource,
            Optional<Sort> sort,
            Optional<Integer> limit,
            Optional<Integer> page
    ) {}

    private SearchModsTool() {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("search_mods", DESCRIPTION, Params.class, params -> {
            try {
                return CompletableFuture.completedFuture(ToolCallResult.text(search(params)));
            } catch (ModDexException e) {
                return CompletableFuture.completedFuture(ToolCallResult.error(e.getMessage()));
            }
        });
    }

    private static String search(Params params) {
        int limit = Math.clamp(params.limit().filter(l -> l > 0).orElse(DEFAULT_LIMIT), 1, MAX_LIMIT);
        int page = Math.max(1, params.page().orElse(1));
        Optional<String> query = params.query().map(String::strip).filter(q -> !q.isEmpty());
        if (params.sort().orElse(null) == Sort.RELEVANCE && query.isEmpty()) {
            throw new ModDexException("Sorting by relevance needs a `query`.");
        }

        Map<String, String> args = new LinkedHashMap<>();
        ProjectType type = params.type().orElse(ProjectType.MOD);
        String nouns = type + "s";
        args.put("type", type.toString());
        query.ifPresent(q -> args.put("q", q));
        params.minecraftVersion().map(String::strip).ifPresent(v -> args.put("minecraft_versions", v));
        params.loader().ifPresent(l -> args.put("loaders", l.toString()));
        params.environment().ifPresent(e -> args.put("environment", e.toString()));
        params.hasSource().filter(Boolean::booleanValue).ifPresent(h -> args.put("has_source", "1"));
        params.sort().ifPresent(s -> args.put("sort", s.queryValue));
        args.put("per_page", Integer.toString(limit));
        args.put("page", Integer.toString(page));

        StringBuilder path = new StringBuilder("/projects");
        args.forEach((key, value) -> path.append(path.indexOf("?") < 0 ? '?' : '&')
                .append(key).append('=').append(ModDexClient.urlEncode(value)));
        Map<String, ZsonValue> response = ModDexClient.getNow(path.toString());

        List<Map<String, ZsonValue>> projects = mapList(response, "data");
        if (projects.isEmpty()) {
            return page > 1 ? "No more matching " + nouns + "." : "No matching " + nouns + " found.";
        }

        StringBuilder sb = new StringBuilder(ModDexFormat.UNTRUSTED_NOTE).append("\n\n");
        Map<String, ZsonValue> meta = map(response, "meta");
        if (meta != null) {
            long total = number(meta, "total");
            long first = (long) (page - 1) * limit + 1;
            sb.append("Showing ").append(first).append('-').append(first + projects.size() - 1)
                    .append(" of ").append(total).append(" matching ").append(nouns).append(".\n\n");
        }
        for (Map<String, ZsonValue> project : projects) {
            appendProject(sb, project, params.minecraftVersion().isEmpty());
        }
        sb.append("---\n").append(ModDexFormat.IMPOSTOR_NOTE);
        return sb.toString();
    }

    private static void appendProject(StringBuilder sb, Map<String, ZsonValue> project, boolean listVersions) {
        sb.append(ModDexFormat.header(project));
        sb.append('\n').append(ModDexFormat.downloadsAndDependents(project));
        String updated = ModDexFormat.date(str(project, "last_updated_at"));
        if (updated != null) {
            sb.append(", updated ").append(updated);
        }

        String loaders = ModDexFormat.loaders(project);
        if (!loaders.isEmpty()) {
            sb.append("\nLoaders: ").append(loaders);
        }
        if (listVersions) {
            List<String> versions = ModDexFormat.releaseVersions(project);
            if (versions.size() > MAX_LISTED_VERSIONS) {
                sb.append("\nMinecraft: ").append(versions.getLast()).append(" to ").append(versions.getFirst())
                        .append(" (").append(versions.size()).append(" versions)");
            } else if (!versions.isEmpty()) {
                sb.append("\nMinecraft: ").append(String.join(", ", versions));
            }
        }
        ModDexFormat.appendPlatforms(sb, project);
        sb.append("\n\n");
    }
}
