/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.core.GpuSupport.Adapter;
import com.nvidia.rtxremix.core.GpuSupport.RayTracing;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Which GPUs may be offered software ray tracing: only those known to lack the hardware. */
class GpuRayTracingTest {
    @ParameterizedTest
    @ValueSource(strings = {
        "NVIDIA GeForce RTX 5070/PCIe/SSE2", "NVIDIA GeForce RTX 3060", "NVIDIA GeForce RTX 2060",
        "NVIDIA GeForce RTX 2080 SUPER/PCIe/SSE2", "NVIDIA GeForce RTX 2050 Laptop GPU", "Quadro RTX 4000",
        "NVIDIA TITAN RTX", "NVIDIA RTX A2000", "NVIDIA RTX 2000 Ada Generation",
        "AMD Radeon RX 9070 XT", "AMD Radeon RX 6400", "AMD Radeon RX 6600 XT", "AMD Radeon PRO W6800",
        "AMD Radeon 780M Graphics", "AMD Radeon(TM) 610M", "AMD Radeon RX 6700 XT (radeonsi, navi22, LLVM 17.0.6)",
        "Intel(R) Arc(TM) A770 Graphics", "Intel(R) Arc(TM) Graphics", "Intel(R) Arc(TM) 140V GPU (16GB)",
        "Apple M3", "Apple M4 Pro"})
    void hardwareIsRecognised(String name) {
        assertEquals(RayTracing.HARDWARE, GpuSupport.rayTracing(name));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "NVIDIA GeForce GTX 1080 Ti/PCIe/SSE2", "NVIDIA GeForce GTX 1660 SUPER", "NVIDIA GeForce GTX 970",
        "NVIDIA GeForce GT 1030", "NVIDIA GeForce MX450", "NVIDIA GeForce 940MX", "NVIDIA TITAN Xp",
        "Quadro P2000", "NVIDIA T1200 Laptop GPU",
        "AMD Radeon RX 5700 XT", "AMD Radeon RX 5500M", "Radeon RX 580 Series", "Radeon RX Vega",
        "AMD Radeon(TM) Vega 8 Graphics", "AMD Radeon VII", "AMD Radeon R9 200 Series", "AMD Radeon HD 7900 Series",
        "AMD Radeon Pro 5500M OpenGL Engine", "AMD Radeon Pro WX 7100", "AMD Radeon PRO W5700",
        "AMD Radeon Graphics (radeonsi, renoir, LLVM 17.0.6, DRM 3.57)",
        "Intel(R) HD Graphics 4600", "Intel(R) UHD Graphics 630", "Mesa Intel(R) UHD Graphics 620 (KBL GT2)",
        "Intel(R) Iris(R) Xe Graphics", "Intel(R) Iris(R) Plus Graphics", "Apple M1", "Apple M1 Pro", "Apple M2 Max"})
    void missingHardwareIsRecognised(String name) {
        assertEquals(RayTracing.NONE, GpuSupport.rayTracing(name));
    }

    /** These names cover chips with and without the hardware, or are not GPUs. */
    @ParameterizedTest
    @ValueSource(strings = {
        "", "AMD Radeon(TM) Graphics", "AMD Radeon Graphics", "Intel(R) Graphics", "NVIDIA A100",
        "Microsoft Basic Render Driver", "llvmpipe (LLVM 17.0.6, 256 bits)", "Parsec Virtual Display Adapter"})
    void ambiguousNamesAreLeftAlone(String name) {
        assertEquals(RayTracing.UNKNOWN, GpuSupport.rayTracing(name));
    }

    @Test
    void anyHardwareInTheMachineRulesSoftwareOut() {
        assertTrue(lacks("NVIDIA GeForce GTX 1070"));
        assertTrue(lacks("Intel(R) UHD Graphics 630", "NVIDIA GeForce GTX 1050"));
        assertTrue(lacks("Parsec Virtual Display Adapter", "AMD Radeon RX 580 Series"));
        assertFalse(lacks("Intel(R) UHD Graphics 630", "NVIDIA GeForce RTX 2060"));
        assertFalse(lacks("Intel(R) UHD Graphics 770", "AMD Radeon RX 6600"));
        assertFalse(lacks("AMD Radeon(TM) Graphics"));
        assertFalse(lacks());
        assertFalse(GpuSupport.lacksRayTracing(null));
    }

    /** A GPU Remix may run on must never be told it lacks the hardware. */
    @ParameterizedTest
    @ValueSource(strings = {"NVIDIA GeForce RTX 4090", "NVIDIA RTX A4000", "AMD Radeon RX 7900 XTX",
        "AMD Radeon PRO W7900", "Intel(R) Arc(TM) B580 Graphics"})
    void remixGpusAreNeverSoftware(String name) {
        assertNotEquals(null, GpuSupport.tierOf(name));
        assertEquals(RayTracing.HARDWARE, GpuSupport.rayTracing(name));
    }

    private static boolean lacks(String... names) {
        return GpuSupport.lacksRayTracing(List.of(names).stream().map(name -> new Adapter(name, "")).toList());
    }
}
