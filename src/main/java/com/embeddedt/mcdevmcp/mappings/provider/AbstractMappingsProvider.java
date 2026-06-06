package com.embeddedt.mcdevmcp.mappings.provider;

import com.embeddedt.mcdevmcp.mappings.Namespace;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import net.fabricmc.mappingio.tree.MappingTreeView;

import java.time.Duration;

public abstract class AbstractMappingsProvider implements MappingsProvider {
    private final LoadingCache<MinecraftVersion, MappingTreeView> mappings = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterWrite(Duration.ofMinutes(20))
            .build(this::loadMappings);

    private final Namespace source, target;

    protected AbstractMappingsProvider(Namespace source, Namespace target) {
        this.source = source;
        this.target = target;
    }

    @Override
    public final Namespace getFromNamespace() {
        return source;
    }

    @Override
    public final Namespace getToNamespace() {
        return target;
    }

    @Override
    public final MappingTreeView getMappingTree(MinecraftVersion version) {
        return mappings.get(version);
    }

    protected abstract MappingTreeView loadMappings(MinecraftVersion version) throws Exception;
}
