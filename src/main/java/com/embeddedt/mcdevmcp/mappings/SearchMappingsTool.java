package com.embeddedt.mcdevmcp.mappings;

import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mappings.provider.IntermediaryMappingsProvider;
import com.embeddedt.mcdevmcp.mappings.provider.MappingsProvider;
import com.embeddedt.mcdevmcp.mappings.provider.MojmapMappingsProvider;
import com.embeddedt.mcdevmcp.mappings.provider.SrgMappingsProvider;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;
import net.fabricmc.mappingio.tree.MappingTreeView;
import org.jspecify.annotations.NonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class SearchMappingsTool {

    private static final String DESCRIPTION = """
            Search Minecraft mappings by intermediary/SRG name or human-readable mapped name.
            Returns matching classes, methods, and fields with their names across namespaces.
            Supports cross-namespace translation (e.g. find yarn name for a mojang name).
            
            Always use exact searches whenever you know the exact source name. They are much more efficient.
            """;

    public record Params(
            String version,
            Namespace source,
            Namespace target,
            String query,
            boolean exact
    ) {}

    private static final List<MappingsProvider> PROVIDERS = List.of(
            new IntermediaryMappingsProvider(),
            new MojmapMappingsProvider(),
            new SrgMappingsProvider()
    );

    private record MappingsQuery(String rawQuery, boolean hasSlash, boolean exact) {
        public MappingsQuery(String rawQuery, boolean exact) {
            this(rawQuery, rawQuery.contains("/"), exact);
        }
    }

    private static final ExecutorService SEARCH_POOL = createSearchPool();

    private static ExecutorService createSearchPool() {
        int threads = Runtime.getRuntime().availableProcessors();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, 10, TimeUnit.SECONDS, new LinkedBlockingDeque<>());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    private sealed interface Mappable permits MappableClass, MappableMember {
        static Mappable fromElement(MappingTreeView.ElementMappingView el, boolean reverse) {
            int ns = reverse ? 0 : -1;

            if (el instanceof MappingTreeView.ClassMappingView) {
                return new MappableClass(el.getName(ns));
            } else if (el instanceof MappingTreeView.MemberMappingView m) {
                boolean isField = el instanceof MappingTreeView.FieldMappingView;
                return new MappableMember(m.getOwner().getName(ns), m.getName(ns), m.getDesc(ns), isField);
            }

            throw new IllegalArgumentException("Unexpected mapping type: " + el.getClass().getName());
        }
    }

    private record MappableClass(String name) implements Mappable {
        @Override
        public @NonNull String toString() {
            return "class " + name;
        }
    }

    private record MappableMember(String owner, String name, String desc, boolean isField) implements Mappable {
        @Override
        public @NonNull String toString() {
            return (isField ? "field" : "method") + " owner: " + owner + " name: " + name + " desc: " + desc;
        }
    }

    public static ToolDefinition<Params> tool() {
        return ToolBuilder.tool("search_mappings", DESCRIPTION, Params.class, params -> {
            if (params.source == params.target) {
                throw new IllegalArgumentException("Source and target namespace should be distinct");
            }

            MinecraftVersion version = MinecraftVersion.parse(params.version());

            if (version.compareTo(MappingsProvider.FIRST_UNOBFUSCATED) >= 0) {
                throw new IllegalArgumentException("Minecraft 26.1+ is unobfuscated. Mappings are not required.");
            }

            var chain = resolveChain(params.source, params.target, version).orElseThrow(() -> new IllegalArgumentException("Cannot translate between " + params.source + " and " + params.target));
            var firstStep = chain.get(0);
            var mappings = firstStep.tree();
            var query = new MappingsQuery(params.query, params.exact);
            // Find all entries in the source namespace
            var entries = searchMappings(mappings, query, firstStep.reversed());
            StringBuilder sb = new StringBuilder();
            StringBuilder unmapped = new StringBuilder();
            int translatedCount = 0;
            int unmappedCount = 0;
            // Now generate a full chain of names for each of them by doing lookups in each provider
            for (var result : entries) {
                var entry = result.mappable();
                var originalEntry = entry;
                boolean sourceValid = switch (entry) {
                    case MappableClass mc -> mc.name() != null;
                    case MappableMember mm -> mm.owner() != null && mm.name() != null;
                };
                if (!sourceValid) {
                    continue;
                }
                for (var link : chain) {
                    int srcNs = link.reversed() ? 0 : -1;
                    MappingTreeView.ElementMappingView mapped;
                    if (entry instanceof MappableClass mc) {
                        mapped = link.tree().getClass(mc.name(), srcNs);
                    } else if (entry instanceof MappableMember mm) {
                        if (mm.isField()) {
                            mapped = link.tree().getField(mm.owner(), mm.name(), mm.desc(), srcNs);
                            if (mapped == null && mm.desc() != null) {
                                // Descriptorless formats (e.g. SRG/TSRG) have null field descriptors.
                                var fallback = link.tree().getField(mm.owner(), mm.name(), null, srcNs);
                                if (fallback != null && fallback.getDesc(srcNs) == null) {
                                    mapped = fallback;
                                }
                            }
                        } else {
                            mapped = link.tree().getMethod(mm.owner(), mm.name(), mm.desc(), srcNs);
                        }
                    } else {
                        throw new IllegalArgumentException("Unexpected type");
                    }
                    if (mapped == null) {
                        entry = null;
                        break;
                    }
                    entry = Mappable.fromElement(mapped, !link.reversed());
                    boolean targetValid = switch (entry) {
                        case MappableClass mc -> mc.name() != null;
                        case MappableMember mm -> mm.owner() != null && mm.name() != null;
                    };
                    if (!targetValid) {
                        entry = null;
                        break;
                    }
                }
                if (entry != null) {
                    sb.append(originalEntry).append(" -> ").append(entry).append('\n');
                    if (++translatedCount >= 15) {
                        break;
                    }
                } else if (unmappedCount < 15) {
                    unmapped.append(originalEntry).append(" -> (unmapped in ").append(params.target).append(")\n");
                    unmappedCount++;
                }
            }
            if (translatedCount == 0 && unmappedCount > 0) {
                return CompletableFuture.completedFuture(ToolCallResult.text(unmapped.toString()));
            }
            return CompletableFuture.completedFuture(ToolCallResult.text(sb.toString()));
        });
    }

    private record SearchResult(Mappable mappable, float differenceScore) {}

    private static List<SearchResult> searchMappings(MappingTreeView mappings, MappingsQuery query, boolean reverse) {
        ArrayList<MappingTreeView.ElementMappingView> mappingViews = new ArrayList<>(mappings.getClasses().size());
        int elements = 0;
        for (var clz : mappings.getClasses()) {
            mappingViews.add(clz);
            elements += clz.getFields().size();
            elements += clz.getMethods().size();
        }
        mappingViews.ensureCapacity(mappingViews.size() + elements);
        for (var clz : mappings.getClasses()) {
            mappingViews.addAll(clz.getMethods());
            mappingViews.addAll(clz.getFields());
        }

        Queue<SearchResult> entries = new ConcurrentLinkedQueue<>();

        List<Future<?>> futures = new ArrayList<>();

        int size = mappingViews.size();
        int threads = Runtime.getRuntime().availableProcessors();
        int chunkSize = Math.max(1, (size + threads - 1) / threads);
        for (int i = 0; i < size; i += chunkSize) {
            int start = i;
            int end = Math.min(i + chunkSize, size);

            futures.add(SEARCH_POOL.submit(() -> {
                collectCandidates(
                        mappingViews.subList(start, end),
                        entries,
                        query,
                        reverse
                );
            }));
        }

        for (Future<?> f : futures) {
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            } catch (ExecutionException e) {
                throw new RuntimeException(e.getCause());
            }
        }

        var results = new ArrayList<>(entries);
        results.sort(Comparator.comparingDouble(e -> e.differenceScore));
        return results;
    }

    private static void collectCandidates(Collection<? extends MappingTreeView.ElementMappingView> elements, Collection<SearchResult> candidates, MappingsQuery query, boolean reverse) {
        for (var el : elements) {
            int ns = reverse ? 0 : -1;
            String candidateName = el.getName(ns);
            if (candidateName == null) {
                continue;
            }
            if (!query.hasSlash) {
                int lastSlash = candidateName.lastIndexOf('/');
                if (lastSlash != -1) {
                    candidateName = candidateName.substring(lastSlash + 1);
                }
            }
            if (query.exact) {
                if (candidateName.equalsIgnoreCase(query.rawQuery)) {
                    candidates.add(new SearchResult(Mappable.fromElement(el, reverse), 0f));
                }
            } else {
                int longestLen = Math.max(candidateName.length(), query.rawQuery().length());
                if (longestLen == 0 || 2L * Math.abs(candidateName.length() - query.rawQuery().length()) >= longestLen) {
                    continue;
                }
                int distance = levenshtein(candidateName, query.rawQuery);
                float differenceScore = (float)distance / longestLen;
                if (differenceScore < 0.5f) {
                    candidates.add(new SearchResult(Mappable.fromElement(el, reverse), differenceScore));
                }
            }
        }
    }

    /**
     * Calculates the Levenshtein distance between two strings.
     * (MIT License, Copyright (c) 2024 nextn-xyz)
     *
     * @param s1 The first string.
     * @param s2 The second string.
     * @return The Levenshtein distance between the two strings.
     */
    private static int levenshtein(String s1, String s2) {
        int len1 = s1.length();
        int len2 = s2.length();
        if (len1 < len2) {
            return levenshtein(s2, s1);
        }

        int[] prev = new int[len2 + 1];
        for (int j = 0; j <= len2; j++) {
            prev[j] = j;
        }

        for (int i = 1; i <= len1; i++) {
            int diag = prev[0];
            prev[0] = i;
            char c1 = s1.charAt(i - 1);
            for (int j = 1; j <= len2; j++) {
                int up = prev[j];
                int cost = c1 == s2.charAt(j - 1) ? 0 : 1;
                prev[j] = Math.min(diag + cost, Math.min(up + 1, prev[j - 1] + 1));
                diag = up;
            }
        }

        return prev[len2];
    }

    public record ResolvedStep(MappingTreeView tree, boolean reversed) {}

    /**
     * Finds the shortest chain of providers to translate from one namespace to another.
     * Returns an ordered list of providers to apply in sequence, or empty if no path exists.
     */
    private static Optional<List<ResolvedStep>> resolveChain(
            Namespace from,
            Namespace to,
            MinecraftVersion version
    ) {
        // Filter to only providers that support this version
        List<MappingsProvider> available = PROVIDERS.stream()
                .filter(p -> p.supportsMinecraftVersion(version))
                .toList();

        record Step(MappingsProvider provider, Namespace predecessor, boolean reversed) {}

        Map<Namespace, Step> visited = new EnumMap<>(Namespace.class);
        Queue<Namespace> queue = new ArrayDeque<>();

        visited.put(from, null); // null = start node, no step needed
        queue.add(from);

        while (!queue.isEmpty()) {
            Namespace current = queue.poll();

            for (MappingsProvider provider : available) {
                Namespace next;
                boolean reversed;

                if (provider.getFromNamespace() == current) {
                    next = provider.getToNamespace();
                    reversed = false;
                } else if (provider.getToNamespace() == current) {
                    next = provider.getFromNamespace();
                    reversed = true;
                } else {
                    continue;
                }

                if (visited.containsKey(next)) continue;

                visited.put(next, new Step(provider, current, reversed));

                if (next == to) {
                    // Reconstruct path by walking parent pointers backwards
                    ArrayList<ResolvedStep> reverseChain = new ArrayList<>();
                    Namespace cursor = next;
                    while (visited.get(cursor) != null) {
                        Step step = visited.get(cursor);
                        reverseChain.add(new ResolvedStep(step.provider().getMappingTree(version), step.reversed()));
                        cursor = step.predecessor();
                    }
                    Collections.reverse(reverseChain);
                    return Optional.of(List.copyOf(reverseChain));
                }

                queue.add(next);
            }
        }

        return Optional.empty();
    }
}
