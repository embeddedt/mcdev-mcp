package com.embeddedt.mcdevmcp.mappings.provider;

import com.embeddedt.mcdevmcp.mappings.Namespace;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;
import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;
import net.fabricmc.mappingio.format.proguard.ProGuardFileReader;
import net.fabricmc.mappingio.tree.MappingTreeView;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static com.embeddedt.mcdevmcp.utils.ZsonValues.map;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.mapList;
import static com.embeddedt.mcdevmcp.utils.ZsonValues.str;

public class MojmapMappingsProvider extends AbstractMappingsProvider {
    public MojmapMappingsProvider() {
        super(Namespace.MOJANG_OFFICIAL, Namespace.OBFUSCATED);
    }

    @Override
    protected MappingTreeView loadMappings(MinecraftVersion version) throws Exception {
        try (var stream = openClientMappingsStream(version)) {
            var tree = new MemoryMappingTree();
            ProGuardFileReader.read(new InputStreamReader(stream, StandardCharsets.UTF_8), tree);
            return tree;
        }
    }

    /**
     * Opens an InputStream for the client mappings (ProGuard) of the given Minecraft version.
     * Resolves the URL via the Mojang version manifest.
     */
    protected static InputStream openClientMappingsStream(MinecraftVersion version) throws Exception {
        String manifestJson = fetchUrl("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json");
        Map<String, ZsonValue> manifest = Zson.parseString(manifestJson);
        List<Map<String, ZsonValue>> versions = mapList(manifest, "versions");

        String versionId = version.toString();
        String versionJsonUrl = null;
        for (Map<String, ZsonValue> v : versions) {
            if (versionId.equals(str(v, "id"))) {
                versionJsonUrl = str(v, "url");
                break;
            }
        }
        if (versionJsonUrl == null) {
            throw new IllegalArgumentException("No version manifest entry found for " + versionId);
        }

        String versionJson = fetchUrl(versionJsonUrl);
        Map<String, ZsonValue> versionMeta = Zson.parseString(versionJson);

        Map<String, ZsonValue> downloads = map(versionMeta, "downloads");
        Map<String, ZsonValue> clientMappings = downloads != null ? map(downloads, "client_mappings") : null;
        if (clientMappings == null) {
            throw new IllegalArgumentException("No client_mappings download for version " + versionId);
        }
        String mappingsUrl = str(clientMappings, "url");

        return new BufferedInputStream(new URL(mappingsUrl).openStream());
    }

    private static String fetchUrl(String url) throws Exception {
        try (InputStream is = new URL(url).openStream()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static final MinecraftVersion FIRST_MOJMAP = new MinecraftVersion(1, 14, 4);

    @Override
    public boolean supportsMinecraftVersion(MinecraftVersion version) {
        return version.compareTo(FIRST_MOJMAP) >= 0 && version.compareTo(FIRST_UNOBFUSCATED) < 0;
    }
}
