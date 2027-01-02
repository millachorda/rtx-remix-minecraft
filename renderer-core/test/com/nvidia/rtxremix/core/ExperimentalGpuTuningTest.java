/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExperimentalGpuTuningTest {
    private final Map<String, String> runtime = new LinkedHashMap<>();

    @Test
    void nvidiaKeepsItsOwnWriter() {
        BiConsumer<String, String> writer = runtime::put;
        assertSame(writer, ExperimentalGpuTuning.writer(false, "rtx.graphicsPreset", key -> "1", writer));
        assertTrue(runtime.isEmpty());
    }

    @Test
    void highKeepsTheShadowCorrectionUnderTheCustomPreset() {
        ExperimentalGpuTuning.writer(true, "rtx.graphicsPreset", key -> "3", runtime::put)
                .accept("rtx.graphicsPreset", "1");
        assertEquals("4", runtime.get("rtx.graphicsPreset"));
        assertEquals("True", runtime.get("rtx.di.enableRayTracedBiasCorrection"));
    }

    @Test
    void theOtherQualitiesAreTheRuntimesOwn() {
        for (String preset : List.of("0", "2", "3")) {
            assertEquals(Map.of("rtx.graphicsPreset", preset),
                    ExperimentalGpuTuning.options("rtx.graphicsPreset", preset));
        }
    }

    @Test
    void theLiveValueIsTunedWithoutWaitingForAChange() {
        ExperimentalGpuTuning.writer(true, "rtx.graphicsPreset", key -> " 1 ", runtime::put);
        assertEquals("4", runtime.get("rtx.graphicsPreset"));
    }

    @Test
    void tunedHighStillReadsAsHigh() {
        runtime.put("rtx.graphicsPreset", "1");
        ExperimentalGpuTuning.writer(true, "rtx.graphicsPreset", runtime::get, runtime::put);
        assertEquals("1", ExperimentalGpuTuning.reader(true, runtime::get).apply("rtx.graphicsPreset"));
        assertEquals("4", ExperimentalGpuTuning.reader(false, runtime::get).apply("rtx.graphicsPreset"));
    }

    @Test
    void textureDetailFollowsTheXessResolution() {
        float previous = Float.NEGATIVE_INFINITY;
        for (String preset : List.of("0", "1", "2", "3")) {
            Map<String, String> options = ExperimentalGpuTuning.options("rtx.xess.preset", preset);
            assertEquals(preset, options.get("rtx.xess.preset"));
            float bias = Float.parseFloat(options.get("rtx.nativeMipBias"));
            assertTrue(bias > previous && bias < 0f, preset + " " + bias);
            previous = bias;
        }
        assertEquals("-1.0", ExperimentalGpuTuning.options("rtx.xess.preset", "2").get("rtx.nativeMipBias"));
    }
}
