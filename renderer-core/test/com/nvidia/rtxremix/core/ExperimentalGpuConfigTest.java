/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.nvidia.rtxremix.core.ExperimentalGpuConfig.Upscaler;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExperimentalGpuConfigTest {
    @Test
    void nvidiaOnlyFeaturesAreOffAndXessIsRequested() {
        Map<String, String> overrides = ExperimentalGpuConfig.startupOverrides();
        assertEquals("False", overrides.get("rtx.dlfg.enable"));
        assertEquals("0", overrides.get("rtx.reflexMode"));
        assertEquals("False", overrides.get("rtx.enableRayReconstruction"));
        assertEquals("1", overrides.get("rtx.raytraceModePreset"));
        assertEquals("2", overrides.get("rtx.dlssPreset"), "any other preset puts the upscaler back to DLSS");
        assertEquals(ExperimentalGpuConfig.XESS_VALUE, overrides.get(ExperimentalGpuConfig.UPSCALER_OPTION));
    }

    @Test
    void explicitOverridesWin() {
        Map<String, String> combined = ExperimentalGpuConfig.withExplicitOverrides(
                Map.of("rtx.upscalerType", "3", "rtx.someOption", "1"));
        assertEquals("3", combined.get("rtx.upscalerType"));
        assertEquals("1", combined.get("rtx.someOption"));
        assertEquals("False", combined.get("rtx.dlfg.enable"));
        assertEquals(ExperimentalGpuConfig.startupOverrides(), ExperimentalGpuConfig.withExplicitOverrides(null));
    }

    @Test
    void resolvedUpscalerValuesAreInterpreted() {
        assertEquals(Upscaler.XESS, ExperimentalGpuConfig.interpret("4"));
        assertEquals(Upscaler.XESS, ExperimentalGpuConfig.interpret(" XeSS "));
        assertEquals(Upscaler.TAAU, ExperimentalGpuConfig.interpret("3"));
        assertEquals(Upscaler.TAAU, ExperimentalGpuConfig.interpret("TAA-U"));
        assertEquals(Upscaler.TAAU, ExperimentalGpuConfig.interpret("taau"));
        assertEquals(Upscaler.OTHER, ExperimentalGpuConfig.interpret("1"));
        assertEquals(Upscaler.OTHER, ExperimentalGpuConfig.interpret("DLSS"));
        assertEquals(Upscaler.OTHER, ExperimentalGpuConfig.interpret(""));
        assertEquals(Upscaler.OTHER, ExperimentalGpuConfig.interpret(null));
    }

    @Test
    void taauIsTriedAsAnIntegerThenByName() {
        assertEquals(List.of("3", "TAAU"), ExperimentalGpuConfig.TAAU_CANDIDATES);
    }
}
