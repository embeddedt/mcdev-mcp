package com.embeddedt.mcdevmcp.mappings.provider;

import com.embeddedt.mcdevmcp.mappings.Namespace;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;
import net.fabricmc.mappingio.tree.MappingTreeView;

public interface MappingsProvider {
    MinecraftVersion FIRST_UNOBFUSCATED = new MinecraftVersion(26, 1, 0);

    Namespace getFromNamespace();
    Namespace getToNamespace();

    MappingTreeView getMappingTree(MinecraftVersion version);
    boolean supportsMinecraftVersion(MinecraftVersion version);
}
