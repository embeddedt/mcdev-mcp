package com.embeddedt.mcdevmcp.moddex;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import dev.nolij.zson.ZsonValue;

import java.util.ArrayList;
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

public final class GetModProjectInfoTool {
    private static final String DESCRIPTION = """
            Get everything ModDex knows about one CurseForge/Modrinth mod: summary, downloads, dependents, \
            authors, license, client/server sides, loaders, every supported Minecraft version, source, issue \
            tracker and wiki links, the latest release on each platform, and optionally the mod page's \
            description.

            Parameters: `platform` (curseforge or modrinth) and `project` (that platform's project ID or slug, \
            e.g. the IDs search_mods prints, or the slug in a mod page URL). Set `includeDescription` for the \
            description as well; it can be several thousand characters. `type` is `mod` (default) or \
            `modpack`; a project of the other type is not found.
            """;

    private static final int MAX_DESCRIPTION_CHARS = 8_000;

    public record Params(
            Platform platform,
            String project,
            Optional<ProjectType> type,
            Optional<Boolean> includeDescription
    ) {}

    private GetModProjectInfoTool() {}

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("get_mod_project_info", DESCRIPTION, Params.class, params -> {
            try {
                return CompletableFuture.completedFuture(ToolCallResult.text(describe(params)));
            } catch (ModDexException e) {
                return CompletableFuture.completedFuture(ToolCallResult.error(e.getMessage()));
            }
        });
    }

    private static String describe(Params params) {
        boolean includeDescription = params.includeDescription().orElse(false);
        Map<String, ZsonValue> data = ModDexClient.lookupProject(params.platform(), params.project(),
                params.type().orElse(ProjectType.MOD), includeDescription);

        StringBuilder sb = new StringBuilder(ModDexFormat.UNTRUSTED_NOTE).append("\n\n");
        sb.append(ModDexFormat.header(data));

        StringBuilder stats = new StringBuilder(ModDexFormat.downloadsAndDependents(data));
        Map<String, ZsonValue> counts = map(data, "counts");
        if (counts != null) {
            stats.append(String.format(Locale.ROOT, " (%,d of them modpacks), %,d dependencies",
                    number(counts, "modpack_dependents"), number(counts, "dependencies")));
        }
        sb.append('\n').append(stats);
        String published = ModDexFormat.date(str(data, "published_at"));
        String updated = ModDexFormat.date(str(data, "last_updated_at"));
        if (published != null) sb.append("\nPublished ").append(published);
        if (updated != null) sb.append(published != null ? ", updated " : "\nUpdated ").append(updated);

        List<String> authors = mapList(data, "authors").stream().map(GetModProjectInfoTool::author).toList();
        if (!authors.isEmpty()) {
            sb.append("\nAuthors: ").append(String.join(", ", authors));
        }
        Map<String, ZsonValue> license = map(data, "license");
        if (license != null) {
            String name = str(license, "name");
            boolean openSource = license.get("open_source") != null
                    && Boolean.TRUE.equals(license.get("open_source").value);
            sb.append("\nLicense: ").append(name != null ? name : "none listed")
                    .append(openSource ? " (open source)" : " (not open source)");
        }
        String client = str(data, "client_side");
        String server = str(data, "server_side");
        if (client != null || server != null) {
            sb.append("\nSides: client ").append(client).append(", server ").append(server);
        }
        String loaders = ModDexFormat.loaders(data);
        if (!loaders.isEmpty()) {
            sb.append("\nLoaders: ").append(loaders);
        }
        List<String> versions = ModDexFormat.releaseVersions(data);
        if (!versions.isEmpty()) {
            sb.append("\nMinecraft: ").append(String.join(", ", versions));
        }

        Map<String, ZsonValue> urls = map(data, "platform_urls");
        if (urls != null) {
            appendLink(sb, "Source", str(urls, "source"));
            appendLink(sb, "Issues", str(urls, "issues"));
            appendLink(sb, "Wiki", str(urls, "wiki"));
            appendLink(sb, "Discord", str(urls, "discord"));
        }
        ModDexFormat.appendPlatforms(sb, data);

        Map<String, ZsonValue> latest = map(data, "latest_version");
        if (latest != null) {
            appendLatest(sb, "CurseForge", map(latest, "curseforge"));
            appendLatest(sb, "Modrinth", map(latest, "modrinth"));
        }

        if (includeDescription) {
            String description = description(data);
            sb.append("\n\n### Description\n\n");
            if (description == null || description.isBlank()) {
                sb.append("(none)");
            } else if (description.length() > MAX_DESCRIPTION_CHARS) {
                sb.append(description, 0, MAX_DESCRIPTION_CHARS).append("\n\n[Description truncated after ")
                        .append(MAX_DESCRIPTION_CHARS).append(" of ").append(description.length())
                        .append(" characters.]");
            } else {
                sb.append(description);
            }
        }

        sb.append("\n\n---\n").append(ModDexFormat.IMPOSTOR_NOTE);
        return sb.toString();
    }

    private static String author(Map<String, ZsonValue> author) {
        String name = str(author, "name");
        List<String> notes = new ArrayList<>();
        String role = str(author, "role");
        if (role != null && !role.isBlank()) notes.add(role);
        ZsonValue org = author.get("is_organization");
        if (org != null && Boolean.TRUE.equals(org.value)) notes.add("organization");
        return notes.isEmpty() ? name : name + " (" + String.join(", ", notes) + ")";
    }

    private static void appendLink(StringBuilder sb, String label, String url) {
        if (url != null) {
            sb.append('\n').append(label).append(": ").append(url);
        }
    }

    private static void appendLatest(StringBuilder sb, String platform, Map<String, ZsonValue> version) {
        if (version == null) return;
        sb.append("\nLatest on ").append(platform).append(": ").append(str(version, "version_number"));
        List<String> details = new ArrayList<>();
        String type = str(version, "release_type");
        if (type != null) details.add(type);
        String released = ModDexFormat.date(str(version, "released_at"));
        if (released != null) details.add(released);
        List<String> mc = strList(version, "minecraft_versions");
        if (!mc.isEmpty()) details.add("MC " + String.join(", ", mc));
        List<String> loaders = strList(version, "loaders");
        if (!loaders.isEmpty()) details.add(String.join(", ", loaders));
        if (!details.isEmpty()) sb.append(" (").append(String.join("; ", details)).append(')');
        String url = str(version, "url");
        if (url != null) sb.append(' ').append(url);
    }

    /** Modrinth's Markdown source when there is one, otherwise CurseForge's HTML converted to Markdown. */
    private static String description(Map<String, ZsonValue> data) {
        Map<String, ZsonValue> modrinth = map(data, "modrinth");
        String markdown = modrinth == null ? null : str(modrinth, "description");
        if (markdown != null && !markdown.isBlank()) {
            return markdown.strip();
        }
        Map<String, ZsonValue> curseforge = map(data, "curseforge");
        String html = curseforge == null ? null : str(curseforge, "description_html");
        return html == null ? null : HtmlToMarkdown.convert(html, "https://www.curseforge.com");
    }
}
