/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Runtime options for an experimental (AMD or Intel) GPU, where NVIDIA-only features
 * must be off: DLSS Frame Generation, Reflex, and DLSS Ray Reconstruction, with XeSS,
 * or failing that TAA-U, as the upscaler.
 *
 * <p>The NVIDIA-only options are applied before the runtime starts, because frame
 * generation is read only when the device is created. The upscaler is requested the
 * same way and read back once the runtime has started.
 */
public final class ExperimentalGpuConfig {
    /** The runtime option that selects the upscaler. */
    public static final String UPSCALER_OPTION = "rtx.upscalerType";
    /** dxvk-remix's {@code UpscalerType}: 0 None, 1 DLSS, 2 NIS, 3 TAA-U, 4 XeSS. */
    public static final String XESS_VALUE = "4";
    public static final String TAAU_VALUE = "3";
    /** Values tried in turn when XeSS was not taken: the TAA-U integer, then its name. */
    public static final List<String> TAAU_CANDIDATES = List.of(TAAU_VALUE, "TAAU");

    /** What the resolved upscaler option reads as. */
    public enum Upscaler {
        XESS,
        TAAU,
        OTHER
    }

    private ExperimentalGpuConfig() {
    }

    /** Options applied before the runtime starts on an experimental GPU, in order. */
    public static Map<String, String> startupOverrides() {
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("rtx.dlfg.enable", "False");
        overrides.put("rtx.reflexMode", "0");
        overrides.put("rtx.enableRayReconstruction", "False");
        // The runtime's DLSS preset is on by default and sets the upscaler back to DLSS, which these GPUs do not
        // have: the game was then drawn at full resolution. 2 is Custom, which leaves the upscaler alone.
        overrides.put("rtx.dlssPreset", "2");
        // rtx.conf picks NVIDIA's ray tracing modes; 1 (Auto) lets the runtime choose for this GPU.
        overrides.put("rtx.raytraceModePreset", "1");
        overrides.put(UPSCALER_OPTION, XESS_VALUE);
        return overrides;
    }

    /**
     * Combines the experimental overrides with the session's explicit ones; an explicit
     * override, such as one from {@code RTXREMIX_EXTRA_RTXCONF}, wins.
     */
    public static Map<String, String> withExplicitOverrides(Map<String, String> explicit) {
        Map<String, String> combined = startupOverrides();
        if (explicit != null) {
            combined.putAll(explicit);
        }
        return combined;
    }

    /** Interprets a resolved {@code rtx.upscalerType}, as an integer or an enum name. */
    public static Upscaler interpret(String resolved) {
        if (resolved == null) {
            return Upscaler.OTHER;
        }
        String value = resolved.strip().toUpperCase(Locale.ROOT).replace("-", "").replace("_", "");
        return switch (value) {
            case XESS_VALUE, "XESS" -> Upscaler.XESS;
            case TAAU_VALUE, "TAAU" -> Upscaler.TAAU;
            default -> Upscaler.OTHER;
        };
    }
}
