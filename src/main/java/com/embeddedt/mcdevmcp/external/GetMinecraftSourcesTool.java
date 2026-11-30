package com.embeddedt.mcdevmcp.external;

import com.embeddedt.mcdevmcp.Constants;
import com.embeddedt.mcdevmcp.enums.ModLoader;
import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import com.embeddedt.mcdevmcp.utils.MinecraftVersion;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipFile;

public class GetMinecraftSourcesTool extends ExternalJVMTool {
    public static final String NEOFORM_RUNTIME_VERSION = "2.0.31";

    public static final GetMinecraftSourcesTool INSTANCE = new GetMinecraftSourcesTool();

    @Override
    public Artifact getArtifact() {
        return new Artifact("net.neoforged", "neoform-runtime", NEOFORM_RUNTIME_VERSION, "all");
    }

    @Override
    public String getMavenRepository() {
        return "https://maven.neoforged.net/releases/";
    }

    private static final MinecraftVersion V1_13 = new MinecraftVersion(1, 13, 0);
    private static final MinecraftVersion V1_20_1 = new MinecraftVersion(1, 20, 1);
    private static final MinecraftVersion V1_20_2 = new MinecraftVersion(1, 20, 2);

    public record Params(String minecraftVersion, ModLoader loader, String loaderVersion) {
        public Params {
            // Strip "<mcversion>-" prefix if the caller included it (e.g. "1.20.1-47.3.0" -> "47.3.0")
            if (loaderVersion != null && loaderVersion.startsWith(minecraftVersion + "-")) {
                loaderVersion = loaderVersion.substring(minecraftVersion.length() + 1);
            }
        }

        @Override
        public String toString() {
            var sb = new StringBuilder(minecraftVersion).append('-').append(loader.name().toLowerCase());
            if (loaderVersion != null && !loaderVersion.isEmpty()) {
                sb.append('-').append(loaderVersion);
            }
            return sb.toString();
        }
    }

    public CompletableFuture<Path> getSources(Params params) {
        // --- 1. Parse & normalize ---
        MinecraftVersion version = MinecraftVersion.parse(params.minecraftVersion());

        var loader = params.loader();
        var loaderVersion = params.loaderVersion();

        // --- 2. Validate loader ---
        if (loader != ModLoader.VANILLA && loader != ModLoader.FORGE && loader != ModLoader.NEOFORGE) {
            throw new IllegalArgumentException(
                    "Unsupported loader: " + loader + ". Only VANILLA, FORGE, and NEOFORGE are accepted.");
        }

        // FORGE and NEOFORGE require a loader version
        if (loader != ModLoader.VANILLA && (loaderVersion == null || loaderVersion.isEmpty())) {
            throw new IllegalArgumentException(
                    "A loader version must be specified for " + loader + " (e.g. \"47.3.0\" for Forge or \"21.1.86\" for NeoForge)");
        }

        // NEOFORGE: only for 1.20.2 and higher
        if (loader == ModLoader.NEOFORGE && version.compareTo(V1_20_2) < 0) {
            throw new IllegalArgumentException(
                    "NEOFORGE is only supported for Minecraft 1.20.2 and higher (got " + version + ")");
        }
        // FORGE: only for 1.13 through 1.20.1
        if (loader == ModLoader.FORGE && version.compareTo(V1_20_1) > 0) {
            throw new IllegalArgumentException(
                    "FORGE is only supported for Minecraft 1.20.1 and lower (got " + version
                    + "). For 1.20.2+, use NEOFORGE.");
        }
        if (loader == ModLoader.FORGE && version.compareTo(V1_13) < 0) {
            throw new IllegalArgumentException(
                    "FORGE is only supported for Minecraft 1.13 and higher (got " + version + ")");
        }

        // --- 3. Prepare output path ---
        // Trees only ever appear here through an atomic rename, so one that exists is complete.
        Path extractedDir = Constants.SESSION_PATH.resolve(params + "-sources");
        if (Files.isDirectory(extractedDir)) {
            return CompletableFuture.completedFuture(extractedDir);
        }

        // --- 4. Build neoform-runtime arguments ---
        List<String> args = new ArrayList<>();
        args.add("run");
        args.add("--dist");
        args.add("joined");

        String sourcesResultKey;
        switch (loader) {
            case NEOFORGE -> {
                args.add("--neoforge");
                args.add("net.neoforged:neoforge:" + loaderVersion + ":userdev");
                sourcesResultKey = "gameSourcesWithNeoForge";
            }
            case FORGE -> {
                args.add("--add-repository");
                args.add("https://maven.minecraftforge.net");
                args.add("--neoforge");
                args.add("net.minecraftforge:forge:" + version + "-" + loaderVersion + ":userdev");
                sourcesResultKey = "gameSourcesWithNeoForge";
            }
            case VANILLA -> {
                var neoFormVersion = NeoFormVersions.resolve(version.toString());
                if (neoFormVersion.isPresent()) {
                    // NeoForm covers 23w31a (the first snapshot after 1.20.1) onward.
                    args.add("--neoform");
                    args.add("net.neoforged:neoform:" + neoFormVersion.get() + "@zip");
                } else {
                    // Older versions have no NeoForm build; fall back to MCPConfig, whose
                    // decompile-time libraries (e.g. net.minecraftforge:mergetool-api) only
                    // live on the Forge maven, not NFRT's default repositories.
                    args.add("--add-repository");
                    args.add("https://maven.minecraftforge.net");
                    args.add("--neoform");
                    args.add("de.oceanlabs.mcp:mcp_config:" + version + "@zip");
                }
                sourcesResultKey = "gameSources";
            }
            default -> throw new IllegalArgumentException("Loader " + loader.name() + " not currently supported");
        }

        Path sourcesJar;
        try {
            sourcesJar = Files.createTempFile("mcdev-sources-", ".jar");
        } catch (IOException e) {
            throw new RuntimeException("Failed to create temporary sources jar", e);
        }

        args.add("--write-result=" + sourcesResultKey + ":" + sourcesJar);

        CompletableFuture<ExternalJVMTool.ToolResult> runFuture;
        try {
            runFuture = runAndWaitForSuccess(args);
        } catch (Throwable t) {
            try {
                Files.deleteIfExists(sourcesJar);
            } catch (IOException ignored) {}
            throw t;
        }

        return runFuture.thenApply($ -> {
            Path tmpDir = null;
            try {
                tmpDir = Files.createTempDirectory(Constants.SESSION_PATH, extractedDir.getFileName() + ".tmp-");
                try (var zip = new ZipFile(sourcesJar.toFile())) {
                    var entries = zip.entries();
                    while (entries.hasMoreElements()) {
                        var entry = entries.nextElement();
                        Path dest = tmpDir.resolve(entry.getName()).normalize();
                        if (!dest.startsWith(tmpDir)) {
                            throw new IOException("Zip entry escapes extraction directory: " + entry.getName());
                        }
                        if (entry.isDirectory()) {
                            Files.createDirectories(dest);
                        } else {
                            Files.createDirectories(dest.getParent());
                            try (var in = zip.getInputStream(entry)) {
                                Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                            }
                        }
                    }
                }
                try {
                    Files.move(tmpDir, extractedDir, StandardCopyOption.ATOMIC_MOVE);
                    tmpDir = null;
                } catch (AtomicMoveNotSupportedException e) {
                    try {
                        Files.move(tmpDir, extractedDir);
                        tmpDir = null;
                    } catch (IOException e2) {
                        if (!Files.isDirectory(extractedDir)) {
                            throw e2;
                        }
                    }
                } catch (IOException e) {
                    // Another call or server published the same tree first.
                    if (!Files.isDirectory(extractedDir)) {
                        throw e;
                    }
                }
                return extractedDir;
            } catch (IOException e) {
                throw new RuntimeException("Failed to extract sources jar", e);
            } finally {
                if (tmpDir != null) {
                    deleteRecursively(tmpDir);
                }
            }
        }).whenComplete(($, err) -> {
            try {
                Files.deleteIfExists(sourcesJar);
            } catch (IOException ignored) {}
        });
    }

    private static void deleteRecursively(Path dir) {
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.delete(p);
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    public static ToolDefinition tool() {
        return ToolBuilder.tool("get_minecraft_source_path",
                "Get folder path of Minecraft & modloader sources",
                Params.class,
                params -> INSTANCE.getSources(params)
                        .thenApply(path -> ToolCallResult.text(path.toAbsolutePath().toString()))
        );
    }
}
