package com.embeddedt.mcdevmcp.external;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NeoFormVersionsTest {
    // A trimmed slice of the real net.neoforged:neoform maven-metadata.xml <versions> list,
    // kept in document (= publish) order.
    private static final List<String> VERSIONS = List.of(
            "23w31a",
            "23w31a-20230819.124900",
            "23w31a-20230821.183055",
            "1.21.1-rc1-20240807.154857",
            "1.21.1-rc1-20240808.070105",
            "1.21.1-20240808.144430",
            "1.21-pre1-20240529.150918",
            "1.21-rc1-20240610.133618",
            "1.21-20240613.152323",
            "1.20.2-20230921.152923",
            "1.20.2-20231016.095323",
            "1.20.2-20231019.002635",
            "26.1-1",
            "26.1.1-rc-1-1",
            "26.1.1-1",
            "26.3-snapshot-1-1",
            "26.3-rc-1-1",
            "26.3-rc-1-2",
            "26.3-rc-2-1",
            "26.3-rc-3-1",
            "26.3-1"
    );

    @Test
    void resolvesBareSnapshot() {
        assertEquals("23w31a-20230821.183055", NeoFormVersions.resolve("23w31a", VERSIONS).orElseThrow());
    }

    @Test
    void doesNotMatchRcBuildForPlainRelease() {
        assertEquals("1.21.1-20240808.144430", NeoFormVersions.resolve("1.21.1", VERSIONS).orElseThrow());
    }

    @Test
    void shortMinorDoesNotMatchLongerVersion() {
        // "1.21" must not match any "1.21.1-..." entry.
        assertEquals("1.21-20240613.152323", NeoFormVersions.resolve("1.21", VERSIONS).orElseThrow());
    }

    @Test
    void picksNewestOfMultipleFinalBuilds() {
        assertEquals("1.20.2-20231019.002635", NeoFormVersions.resolve("1.20.2", VERSIONS).orElseThrow());
    }

    @Test
    void twentySixSeriesReleaseCounterDoesNotMatchRc() {
        assertEquals("26.3-1", NeoFormVersions.resolve("26.3", VERSIONS).orElseThrow());
    }

    @Test
    void doesNotMatchLongerDottedVersion() {
        // "26.1" must resolve to its own release build, not accidentally match "26.1.1-..." entries.
        assertEquals("26.1-1", NeoFormVersions.resolve("26.1", VERSIONS).orElseThrow());
    }

    @Test
    void explicitPrereleaseRequestResolves() {
        assertEquals("26.3-rc-3-1", NeoFormVersions.resolve("26.3-rc-3", VERSIONS).orElseThrow());
    }

    @Test
    void noMatchReturnsEmpty() {
        assertTrue(NeoFormVersions.resolve("1.20.1", VERSIONS).isEmpty());
    }
}
