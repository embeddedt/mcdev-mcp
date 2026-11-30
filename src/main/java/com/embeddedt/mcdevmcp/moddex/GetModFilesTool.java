package com.embeddedt.mcdevmcp.moddex;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import dev.nolij.zson.ZsonValue;

import java.util.ArrayList;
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
import static com.embeddedt.mcdevmcp.utils.ZsonValues.strList;

public final class GetModFilesTool {
    private static final String DESCRIPTION = """
            List a CurseForge/Modrinth mod's released files, newest first, each with a ready-to-use Maven \
            coordinate for depending on it from Gradle (CurseMaven for CurseForge, Modrinth's Maven for Modrinth).

            Parameters: `platform` (curseforge or modrinth) and `project` (that platform's project ID or slug, \
            e.g. from search_mods); files are listed from the same platform. Optional filters: \
            `minecraftVersion` (exact, e.g. "1.21.1"), `loader` and `releaseType`. `includeChangelog` adds each \
            release's changelog. `limit` (default 10, max 50; max 10 with changelogs) and `page`.

            Only per-project dependencies are known (see get_mod_project_info), not which ones a given file needs.
            """;

    private static final int DEFAULT_LIMIT = 10;
    private static final int MAX_LIMIT = 50;
    private static final int MAX_LIMIT_WITH_CHANGELOG = 10;
    private static final int MAX_CHANGELOG_CHARS = 2_000;

    public enum ReleaseType {
        RELEASE, BETA, ALPHA;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record Params(
            Platform platform,
            String project,
            Optional<String> minecraftVersion,
            Optional<SearchModsTool.Loader> loader,
            Optional<ReleaseType> releaseType,
            Optional<Boolean> includeChangelog,
            Optional<Integer> limit,
            Optional<Integer> page
    ) {}

    private GetModFilesTool() {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("get_mod_files", DESCRIPTION, Params.class, params -> {
            try {
                return CompletableFuture.completedFuture(ToolCallResult.text(listFiles(params)));
            } catch (ModDexException e) {
                return CompletableFuture.completedFuture(ToolCallResult.error(e.getMessage()));
            }
        });
    }

    private static String listFiles(Params params) {
        boolean includeChangelog = params.includeChangelog().orElse(false);
        int maxLimit = includeChangelog ? MAX_LIMIT_WITH_CHANGELOG : MAX_LIMIT;
        int limit = Math.clamp(params.limit().filter(l -> l > 0).orElse(DEFAULT_LIMIT), 1, maxLimit);
        int page = Math.max(1, params.page().orElse(1));
        Platform platform = params.platform();

        Map<String, ZsonValue> project = ModDexClient.lookupProject(platform, params.project(), ProjectType.MOD, false);

        Map<String, String> args = new LinkedHashMap<>();
        args.put("platform", platform.toString());
        params.minecraftVersion().map(String::strip).filter(v -> !v.isEmpty())
                .ifPresent(v -> args.put("minecraft_version", v));
        params.loader().ifPresent(l -> args.put("loader", l.toString()));
        params.releaseType().ifPresent(t -> args.put("release_type", t.toString()));
        if (includeChangelog) args.put("include", "changelog");
        args.put("per_page", Integer.toString(limit));
        args.put("page", Integer.toString(page));

        StringBuilder path = new StringBuilder("/projects/").append(number(project, "id")).append("/files");
        args.forEach((key, value) -> path.append(path.indexOf("?") < 0 ? '?' : '&')
                .append(key).append('=').append(ModDexClient.urlEncode(value)));
        Map<String, ZsonValue> response = ModDexClient.getNow(path.toString());

        List<Map<String, ZsonValue>> files = mapList(response, "data");
        if (files.isEmpty()) {
            Map<String, ZsonValue> meta = map(response, "meta");
            List<String> platforms = meta == null ? List.of() : strList(meta, "platforms");
            String message = page > 1 ? "No more matching files." : "No matching files on " + platform + ".";
            if (page == 1 && !platforms.contains(platform.toString()) && !platforms.isEmpty()) {
                message += " This mod's files are on: " + String.join(", ", platforms)
                        + ". Pass that platform's project ID to list them.";
            }
            return message;
        }

        List<Map<String, ZsonValue>> listings = mapList(project, "sources").stream()
                .filter(s -> platform.toString().equals(str(s, "platform")))
                .toList();

        StringBuilder sb = new StringBuilder(ModDexFormat.UNTRUSTED_NOTE).append("\n\n");
        sb.append("## ").append(str(project, "name")).append(" files on ").append(platform == Platform.CURSEFORGE
                ? "CurseForge" : "Modrinth").append('\n');
        Map<String, ZsonValue> meta = map(response, "meta");
        if (meta != null) {
            long first = (long) (page - 1) * limit + 1;
            sb.append("Showing ").append(first).append('-').append(first + files.size() - 1)
                    .append(" of ").append(number(meta, "total")).append(" files.\n");
        }
        sb.append(platform == Platform.CURSEFORGE
                ? "Maven repository: https://cursemaven.com (group `curse.maven`)"
                : "Maven repository: https://api.modrinth.com/maven (group `maven.modrinth`)").append("\n\n");

        for (Map<String, ZsonValue> file : files) {
            appendFile(sb, file, platform, listings, includeChangelog);
        }
        sb.append("---\n").append(ModDexFormat.IMPOSTOR_NOTE);
        return sb.toString();
    }

    private static void appendFile(StringBuilder sb, Map<String, ZsonValue> file, Platform platform,
                                   List<Map<String, ZsonValue>> listings, boolean includeChangelog) {
        sb.append("### ").append(str(file, "display_name")).append('\n');
        List<String> details = new ArrayList<>();
        String fileName = str(file, "file_name");
        if (fileName != null) details.add(fileName);
        // CurseForge has no version field, so ModDex's version_number there is a guess (sometimes the MC version).
        String version = platform == Platform.MODRINTH ? str(file, "version_number") : null;
        if (version != null) details.add("version " + version);
        String type = str(file, "release_type");
        if (type != null) details.add(type);
        String released = ModDexFormat.date(str(file, "released_at"));
        if (released != null) details.add(released);
        List<String> mc = strList(file, "minecraft_versions");
        if (!mc.isEmpty()) details.add("MC " + String.join(", ", mc));
        List<String> loaders = strList(file, "loaders");
        if (!loaders.isEmpty()) details.add(String.join(", ", loaders));
        sb.append(String.join("; ", details));

        String coordinate = coordinate(file, platform, listings);
        sb.append("\nMaven: ").append(coordinate != null ? coordinate : "unknown (its listing is delisted)");
        String page = str(file, "platform_url");
        if (page != null) sb.append("\nPage: ").append(page);

        if (includeChangelog) {
            String html = str(file, "changelog_html");
            String changelog = html == null ? "" : HtmlToMarkdown.convert(html,
                    platform == Platform.CURSEFORGE ? "https://www.curseforge.com" : "https://modrinth.com");
            if (!changelog.isEmpty()) {
                if (changelog.length() > MAX_CHANGELOG_CHARS) {
                    changelog = changelog.substring(0, MAX_CHANGELOG_CHARS) + "\n\n[Changelog truncated; see "
                            + (page != null ? page : "the file's page") + "]";
                }
                sb.append("\n\nChangelog:\n").append(changelog);
            }
        }
        sb.append("\n\n");
    }

    /**
     * ModDex merges per-loader listings into one project, and both Mavens reject a file under the wrong project,
     * so the project comes from the listing whose URL the file's page is under.
     */
    private static String coordinate(Map<String, ZsonValue> file, Platform platform,
                                     List<Map<String, ZsonValue>> listings) {
        Map<String, ZsonValue> listing = matchListing(str(file, "platform_url"), listings);
        if (listing == null) {
            listing = matchListing(str(file, "download_url"), listings);
        }
        if (listing == null && listings.size() == 1) {
            listing = listings.getFirst();
        }
        if (listing == null) return null;

        String projectId = idStr(listing, "platform_id");
        if (platform == Platform.CURSEFORGE) {
            String fileId = idStr(file, "curseforge_file_id");
            if (projectId == null || fileId == null) return null;
            String url = str(listing, "url");
            String slug = url == null ? "mod" : url.substring(url.lastIndexOf('/') + 1);
            if (slug.isEmpty()) slug = "mod";
            return "curse.maven:" + slug + "-" + projectId + ":" + fileId;
        }
        String versionId = idStr(file, "modrinth_version_id");
        if (projectId == null || versionId == null) return null;
        return "maven.modrinth:" + projectId + ":" + versionId;
    }

    private static Map<String, ZsonValue> matchListing(String url, List<Map<String, ZsonValue>> listings) {
        if (url == null) return null;
        return listings.stream()
                .filter(l -> str(l, "url") != null && url.startsWith(str(l, "url") + "/"))
                .findFirst().orElse(null);
    }

    private static String idStr(Map<String, ZsonValue> obj, String field) {
        ZsonValue v = obj.get(field);
        if (v == null || v.value == null) return null;
        if (v.value instanceof String s) return s;
        if (v.value instanceof Number n) return Long.toString(n.longValue());
        return null;
    }
}
