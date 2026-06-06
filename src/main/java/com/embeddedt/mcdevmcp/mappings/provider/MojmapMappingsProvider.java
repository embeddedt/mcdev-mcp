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

        @SuppressWarnings("unchecked")
        List<Map<String, ZsonValue>> versions =
                (List<Map<String, ZsonValue>>) manifest.get("versions").value;

        String versionId = version.toString();
        String versionJsonUrl = null;
        for (Map<String, ZsonValue> v : versions) {
            if (versionId.equals(v.get("id").value)) {
                versionJsonUrl = (String) v.get("url").value;
                break;
            }
        }
        if (versionJsonUrl == null) {
            throw new IllegalArgumentException("No version manifest entry found for " + versionId);
        }

        String versionJson = fetchUrl(versionJsonUrl);
        Map<String, ZsonValue> versionMeta = Zson.parseString(versionJson);

        @SuppressWarnings("unchecked")
        Map<String, ZsonValue> downloads =
                (Map<String, ZsonValue>) versionMeta.get("downloads").value;

        ZsonValue clientMappingsEntry = downloads.get("client_mappings");
        if (clientMappingsEntry == null) {
            throw new IllegalArgumentException("No client_mappings download for version " + versionId);
        }
        @SuppressWarnings("unchecked")
        Map<String, ZsonValue> clientMappings =
                (Map<String, ZsonValue>) clientMappingsEntry.value;
        String mappingsUrl = (String) clientMappings.get("url").value;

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
