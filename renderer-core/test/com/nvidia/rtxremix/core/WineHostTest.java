/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WineHostTest {
    @Test
    void onlyAWinePrefixCounts(@TempDir Path root) throws IOException {
        assertFalse(WineHost.detect(null));
        assertFalse(WineHost.detect(root.toString()));
        Files.createDirectories(root.resolve("system32"));
        Files.createFile(root.resolve("system32").resolve("winecfg.exe"));
        assertTrue(WineHost.detect(root.toString()));
    }

    @Test
    void frameGenerationIsOffUnlessAskedFor() {
        assertEquals("False", WineHost.withExplicitOverrides(Map.of(), false).get("rtx.dlfg.enable"));
        assertFalse(WineHost.withExplicitOverrides(Map.of(), true).containsKey("rtx.dlfg.enable"));
        assertEquals("True", WineHost.withExplicitOverrides(Map.of("rtx.dlfg.enable", "True"), false).get("rtx.dlfg.enable"));
    }

    @Test
    void presentMeteringIsAlwaysOff() {
        assertEquals("False", WineHost.withExplicitOverrides(Map.of(), true).get("rtx.dlfg.enablePresentMetering"));
    }
}
