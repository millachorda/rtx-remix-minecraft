/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Whether this Windows Java runs on Linux, through Wine or Proton. The path tracer works there,
 * but DLSS Frame Generation hangs: its presenter relies on how Windows treats semaphores and
 * suboptimal swapchains. A Vulkan layer on the Linux side can supply that; whoever installs one
 * starts the game with {@code -Drtxremix.linuxFrameGeneration=true} to get the setting back.
 */
public final class WineHost {
    /** Says that the Linux side has the Vulkan layer DLSS Frame Generation needs. */
    public static final String FRAME_GENERATION_PROPERTY = "rtxremix.linuxFrameGeneration";

    private static final boolean DETECTED = detect(System.getenv("SystemRoot"));

    private WineHost() {
    }

    public static boolean detected() {
        return DETECTED;
    }

    /** Whether DLSS Frame Generation may run: always on Windows, on Linux only when asked for. */
    public static boolean frameGenerationAllowed() {
        return !DETECTED || Boolean.getBoolean(FRAME_GENERATION_PROPERTY);
    }

    /** Every Wine prefix holds Wine's own settings program; Windows never does. */
    static boolean detect(String systemRoot) {
        return systemRoot != null && !systemRoot.isBlank()
                && Files.isRegularFile(Path.of(systemRoot, "system32", "winecfg.exe"));
    }

    /** The start-up options Wine needs; an explicit override, as from RTXREMIX_EXTRA_RTXCONF, wins. */
    public static Map<String, String> withExplicitOverrides(Map<String, String> explicit, boolean frameGeneration) {
        Map<String, String> combined = new LinkedHashMap<>();
        // VK_NV_present_metering does not work through Wine.
        combined.put("rtx.dlfg.enablePresentMetering", "False");
        if (!frameGeneration) {
            combined.put("rtx.dlfg.enable", "False");
        }
        combined.putAll(explicit);
        return combined;
    }
}
