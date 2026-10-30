package com.embeddedt.mcdevmcp;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

public class Constants {
    public static final String VERSION = Optional.ofNullable(Constants.class.getPackage())
            .map(Package::getImplementationVersion)
            .orElse("unknown");

    public static final Path CACHE_PATH = Paths.get(System.getProperty("user.home")).resolve(".cache").resolve("mcdev-mcp");

    // Shared by every running server, so it must never be cleaned up by any one of them.
    public static final Path SESSION_PATH = Paths.get(System.getProperty("java.io.tmpdir")).resolve("mcdev-mcp");

    static {
        for (var path : List.of(CACHE_PATH, SESSION_PATH)) {
            try {
                Files.createDirectories(path);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }
}
