package com.embeddedt.mcdevmcp.mappings.provider;

import com.embeddedt.mcdevmcp.mappings.Namespace;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;
import net.fabricmc.mappingio.format.tiny.Tiny2FileReader;
import net.fabricmc.mappingio.tree.MappingTreeView;
import net.fabricmc.mappingio.tree.MemoryMappingTree;

import java.io.BufferedInputStream;
import java.io.FileNotFoundException;
import java.io.InputStreamReader;
import java.net.URL;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class IntermediaryMappingsProvider extends AbstractMappingsProvider {
    public IntermediaryMappingsProvider() {
        super(Namespace.OBFUSCATED, Namespace.INTERMEDIARY);
    }

    @Override
    protected MappingTreeView loadMappings(MinecraftVersion version) throws Exception {
        String intermediaryUrl = "https://maven.fabricmc.net/net/fabricmc/intermediary/"
                + version + "/intermediary-" + version + "-v2.jar";

        try (var stream = new URL(intermediaryUrl).openStream()) {
            try (var zis = new ZipInputStream(new BufferedInputStream(stream))) {
                ZipEntry ze;
                while ((ze = zis.getNextEntry()) != null) {
                    if (!ze.isDirectory() && ze.getName().endsWith("/mappings.tiny")) {
                        MemoryMappingTree tree = new MemoryMappingTree();
                        Tiny2FileReader.read(new InputStreamReader(zis), tree);
                        return tree;
                    }
                }

                throw new FileNotFoundException("mappings.tiny not found in intermediary jar");
            }
        } catch (FileNotFoundException ignored) {
        }

        throw new IllegalArgumentException("No intermediary mappings found for version " + version);
    }

    private static final MinecraftVersion FIRST_INTERMEDIARY = new MinecraftVersion(1, 14, 0);

    @Override
    public boolean supportsMinecraftVersion(MinecraftVersion version) {
        return version.compareTo(FIRST_INTERMEDIARY) >= 0 && version.compareTo(FIRST_UNOBFUSCATED) < 0;
    }
}
