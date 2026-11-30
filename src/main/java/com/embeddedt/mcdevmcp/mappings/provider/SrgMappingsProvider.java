package com.embeddedt.mcdevmcp.mappings.provider;

import com.embeddedt.mcdevmcp.mappings.Namespace;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;
import net.fabricmc.mappingio.format.srg.SrgFileReader;
import net.fabricmc.mappingio.format.srg.TsrgFileReader;
import net.fabricmc.mappingio.tree.MappingTreeView;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

import java.io.BufferedInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class SrgMappingsProvider extends AbstractMappingsProvider {
    private static final MinecraftVersion FIRST_SRG = new MinecraftVersion(1, 6, 4);
    private static final MinecraftVersion FIRST_TSRG = new MinecraftVersion(1, 13, 0);

    public SrgMappingsProvider() {
        super(Namespace.OBFUSCATED, Namespace.SRG);
    }

    @Override
    protected MappingTreeView loadMappings(MinecraftVersion version) throws Exception {
        var result = openSrgStream(version);
        try {
            var tree = new MemoryMappingTree();
            var reader = new InputStreamReader(result.stream, StandardCharsets.UTF_8);
            if (result.isTsrg) {
                TsrgFileReader.read(reader, tree);
            } else {
                SrgFileReader.read(reader, tree);
            }
            return tree;
        } finally {
            result.stream.close();
        }
    }

    public record SrgResult(InputStream stream, boolean isTsrg) {}

    /**
     * Downloads the appropriate Forge Maven artifact for the given version and returns
     * a stream positioned at the joined.srg (<=1.12.2) or joined.tsrg (>=1.13) entry.
     */
    protected static SrgResult openSrgStream(MinecraftVersion version) throws Exception {
        boolean tsrg = version.compareTo(FIRST_TSRG) >= 0;

        String zipUrl;
        String entryName;
        if (tsrg) {
            zipUrl = "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp_config/"
                    + version + "/mcp_config-" + version + ".zip";
            entryName = "joined.tsrg";
        } else {
            zipUrl = "https://maven.minecraftforge.net/de/oceanlabs/mcp/mcp/"
                    + version + "/mcp-" + version + "-srg.zip";
            entryName = "joined.srg";
        }

        ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new URL(zipUrl).openStream()));
        try {
            ZipEntry ze;
            while ((ze = zis.getNextEntry()) != null) {
                if (!ze.isDirectory() && ze.getName().endsWith(entryName)) {
                    return new SrgResult(zis, tsrg);
                }
            }
        } catch (Throwable t) {
            try {
                zis.close();
            } catch (Throwable suppressed) {
                t.addSuppressed(suppressed);
            }
            throw t;
        }
        zis.close();
        throw new FileNotFoundException(entryName + " not found in " + zipUrl);
    }

    @Override
    public boolean supportsMinecraftVersion(MinecraftVersion version) {
        return version.compareTo(FIRST_SRG) >= 0 && version.compareTo(FIRST_UNOBFUSCATED) < 0;
    }
}
