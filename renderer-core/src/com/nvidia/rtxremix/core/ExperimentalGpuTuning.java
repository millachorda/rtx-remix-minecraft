/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * What the quality settings write to the runtime on an AMD or Intel GPU.
 *
 * <p>High: the runtime's High traces light for every pixel on these GPUs, because its sparse
 * rendering needs DLSS Ray Reconstruction. Its Medium is about 8 % faster but darkens lamp
 * light by 7 %, all of it from one option: {@value #SHADOW_CORRECTION} off. Here High is Medium
 * with that option on, which looks the same as High. The runtime ignores single options under its own presets,
 * so they are written under its Custom preset.
 *
 * <p>XeSS quality: the runtime adds the texture detail bias for XeSS twice with opposite signs,
 * so textures stay as blurred as the low render resolution makes them. The missing bias goes
 * into {@value #MIP_BIAS}, which the runtime adds on top.
 */
public final class ExperimentalGpuTuning {
    static final String GRAPHICS_PRESET = "rtx.graphicsPreset";
    static final String XESS_PRESET = "rtx.xess.preset";
    static final String MIP_BIAS = "rtx.nativeMipBias";
    static final String SHADOW_CORRECTION = "rtx.di.enableRayTracedBiasCorrection";
    private static final String HIGH = "1";
    private static final String CUSTOM = "4";
    /** Output over render width of XeSS Ultra Performance, Performance, Balanced and Quality. */
    private static final double[] XESS_SCALE = {3.0, 2.3, 2.0, 1.7};
    private static final Map<String, String> TUNED_HIGH = tunedHigh();

    private ExperimentalGpuTuning() {
    }

    private static Map<String, String> tunedHigh() {
        Map<String, String> options = new LinkedHashMap<>();
        options.put(GRAPHICS_PRESET, CUSTOM);
        options.put("rtx.integrateIndirectMode", "3");
        options.put("rtx.pathMinBounces", "0");
        options.put("rtx.pathMaxBounces", "2");
        options.put("rtx.enableTransmissionApproximationInIndirectRays", "True");
        options.put("rtx.enableUnorderedEmissiveParticlesInIndirectRays", "False");
        options.put("rtx.denoiseDirectAndIndirectLightingSeparately", "False");
        options.put("rtx.neeCache.enable", "False");
        options.put("rtx.enableUnorderedResolveInIndirectRays", "False");
        options.put(SHADOW_CORRECTION, "True");
        options.put("rtx.enableStochasticAlphaBlend", "False");
        options.put("rtx.postfx.enable", "False");
        options.put("rtx.russianRouletteMaxContinueProbability", "0.7");
        options.put("rtx.russianRoulette1stBounceMinContinueProbability", "0.4");
        options.put("rtx.spatiallyHashedRadianceCache.targetNumUpdateRecords", "32768");
        options.put("rtx.spatiallyHashedRadianceCache.combineUpdateAndQuery", "True");
        options.put("rtx.volumetrics.froxelGridResolutionScale", "16");
        return options;
    }

    /**
     * The writer the graphics and XeSS quality settings use: {@code writer} itself on an NVIDIA
     * GPU. On the others it also writes the live value of {@code option} once, since a setting
     * that already holds its saved value writes nothing.
     */
    public static BiConsumer<String, String> writer(boolean experimental, String option,
            Function<String, String> reader, BiConsumer<String, String> writer) {
        if (!experimental) {
            return writer;
        }
        BiConsumer<String, String> tuned = (key, value) -> options(key, value).forEach(writer);
        String live = reader.apply(option);
        if (live != null) {
            tuned.accept(option, live.strip());
        }
        return tuned;
    }

    /** Reads the quality back as the player chose it: the Custom preset written for High is High. */
    public static Function<String, String> reader(boolean experimental, Function<String, String> reader) {
        return experimental ? key -> {
            String value = reader.apply(key);
            return GRAPHICS_PRESET.equals(key) && value != null && CUSTOM.equals(value.strip()) ? HIGH : value;
        } : reader;
    }

    /** The runtime options that stand for {@code key = value} on an experimental GPU, in order. */
    static Map<String, String> options(String key, String value) {
        if (GRAPHICS_PRESET.equals(key) && HIGH.equals(value)) {
            return TUNED_HIGH;
        }
        Map<String, String> options = new LinkedHashMap<>();
        options.put(key, value);
        if (XESS_PRESET.equals(key) && value.matches("[0-3]")) {
            double scale = XESS_SCALE[Integer.parseInt(value)];
            options.put(MIP_BIAS, Float.toString((float) (-Math.log(scale) / Math.log(2.0))));
        }
        return options;
    }
}
