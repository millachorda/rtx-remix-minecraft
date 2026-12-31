/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.core.GpuSupport.Adapter;
import com.nvidia.rtxremix.core.GpuSupport.Status;
import com.nvidia.rtxremix.core.GpuSupport.Tier;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GpuSupportTest {
    private static final String NVIDIA = "NVIDIA Corporation";
    private static final String AMD = "ATI Technologies Inc.";
    private static final String INTEL = "Intel";
    private static final String CURRENT_GL = "4.6.0 NVIDIA 616.92";

    @ParameterizedTest
    @ValueSource(strings = {
        "NVIDIA GeForce RTX 3060/PCIe/SSE2",
        "NVIDIA GeForce RTX 3080 Ti/PCIe/SSE2",
        "NVIDIA GeForce RTX 4070 Laptop GPU/PCIe/SSE2",
        "NVIDIA GeForce RTX 4090",
        "NVIDIA GeForce RTX 5090/PCIe/SSE2",
        "NVIDIA GeForce RTX 5070 Ti",
        "NVIDIA RTX A4000/PCIe/SSE2",
        "NVIDIA RTX A500 Laptop GPU",
        "NVIDIA RTX 2000 Ada Generation",
        "NVIDIA RTX 6000 Ada Generation/PCIe/SSE2",
        "NVIDIA RTX PRO 6000 Blackwell Workstation Edition",
    })
    void rtx30SeriesAndNewerAreSupported(String renderer) {
        assertTrue(GpuSupport.isSupportedModel(renderer), renderer);
        assertEquals(Tier.NVIDIA, GpuSupport.tierOf(renderer));
        assertEquals(Status.SUPPORTED_NVIDIA,
                GpuSupport.classifyGlContext(NVIDIA, renderer, CURRENT_GL, true).status());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "NVIDIA GeForce RTX 2080 SUPER/PCIe/SSE2",
        "NVIDIA GeForce RTX 2060",
        "NVIDIA GeForce GTX 1080 Ti/PCIe/SSE2",
        "NVIDIA GeForce GTX 1660 SUPER",
        "NVIDIA GeForce MX450",
        "Quadro RTX 4000/PCIe/SSE2",
        "NVIDIA TITAN RTX",
        "Quadro P2000",
    })
    void olderNvidiaGpusAreUnsupported(String renderer) {
        assertFalse(GpuSupport.isSupportedModel(renderer), renderer);
        assertNull(GpuSupport.tierOf(renderer));
        assertEquals(Status.UNSUPPORTED, GpuSupport.classifyGlContext(NVIDIA, renderer, CURRENT_GL, true).status());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "AMD Radeon RX 6600",
        "AMD Radeon RX 6600 XT",
        "AMD Radeon RX 6800M",
        "AMD Radeon RX 7900 XTX",
        "AMD Radeon RX 7600S",
        "AMD Radeon RX 9070 XT",
        "Radeon RX 6700 XT",
        "AMD Radeon PRO W7800",
        "AMD Radeon PRO W6600",
    })
    void rdna2AndNewerRadeonsAreExperimental(String renderer) {
        assertTrue(GpuSupport.isExperimentalAmdModel(renderer), renderer);
        assertEquals(Tier.EXPERIMENTAL_AMD, GpuSupport.tierOf(renderer));
        GpuSupport.Verdict verdict = GpuSupport.classifyGlContext(AMD, renderer, "4.6.0 Core Profile Context 24.10.1", true);
        assertEquals(Status.EXPERIMENTAL_AMD, verdict.status());
        assertTrue(verdict.allowed());
        assertTrue(verdict.experimental());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "AMD Radeon(TM) Graphics",
        "AMD Radeon 780M Graphics",
        "AMD Radeon(TM) 8060S Graphics",
        "AMD Radeon RX 5700 XT",
        "AMD Radeon RX 5500M",
        "Radeon RX 580 Series",
        "AMD Radeon RX Vega 56",
        "AMD Radeon Pro W5700",
    })
    void integratedAndPreRdna2RadeonsAreUnsupported(String renderer) {
        assertFalse(GpuSupport.isExperimentalAmdModel(renderer), renderer);
        assertNull(GpuSupport.tierOf(renderer));
        assertEquals(Status.UNSUPPORTED, GpuSupport.classifyGlContext(AMD, renderer, "4.6.0", true).status());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Intel(R) Arc(TM) A770 Graphics",
        "Intel(R) Arc(TM) A380 Graphics",
        "Intel(R) Arc(TM) A370M Graphics",
        "Intel(R) Arc(TM) B580 Graphics",
        "Intel(R) Arc(TM) Pro A60 Graphics",
    })
    void discreteIntelArcIsExperimental(String renderer) {
        assertTrue(GpuSupport.isExperimentalIntelModel(renderer), renderer);
        assertEquals(Tier.EXPERIMENTAL_INTEL, GpuSupport.tierOf(renderer));
        assertEquals(Status.EXPERIMENTAL_INTEL,
                GpuSupport.classifyGlContext(INTEL, renderer, "4.6.0 - Build 32.0.101.6078", true).status());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Intel(R) UHD Graphics 770",
        "Intel(R) Iris(R) Xe Graphics",
        "Intel(R) Arc(TM) Graphics",
        "Intel(R) Arc(TM) 140V GPU (16GB)",
    })
    void integratedIntelGraphicsAreUnsupported(String renderer) {
        assertFalse(GpuSupport.isExperimentalIntelModel(renderer), renderer);
        assertEquals(Status.UNSUPPORTED, GpuSupport.classifyGlContext(INTEL, renderer, "4.6.0", true).status());
    }

    @Test
    void experimentalGpusAreUnsupportedWhenNotAllowed() {
        GpuSupport.Verdict amd = GpuSupport.classifyGlContext(AMD, "AMD Radeon RX 7900 XTX", "4.6.0", false);
        assertEquals(Status.UNSUPPORTED, amd.status());
        assertFalse(amd.allowed());
        assertEquals(Status.UNSUPPORTED,
                GpuSupport.classifyGlContext(INTEL, "Intel(R) Arc(TM) A770 Graphics", "4.6.0", false).status());
        assertEquals(Status.SUPPORTED_NVIDIA,
                GpuSupport.classifyGlContext(NVIDIA, "NVIDIA GeForce RTX 4080", CURRENT_GL, false).status());
    }

    @Test
    void otherGpusAreUnsupported() {
        assertEquals(Status.UNSUPPORTED, GpuSupport.classifyGlContext(
                "Microsoft Corporation", "GDI Generic", "1.1.0", true).status());
    }

    @Test
    void anOldDriverOnASupportedGpuIsReportedAsSuch() {
        GpuSupport.Verdict verdict = GpuSupport.classifyGlContext(
                NVIDIA, "NVIDIA GeForce RTX 4080/PCIe/SSE2", "4.6.0 NVIDIA 560.94", true);
        assertEquals(Status.DRIVER_TOO_OLD, verdict.status());
        assertFalse(verdict.allowed());
        assertTrue(verdict.detail().contains("560.94"), verdict.detail());
    }

    @Test
    void anUnreadableGlVersionDoesNotBlockASupportedGpu() {
        assertTrue(GpuSupport.classifyGlContext(NVIDIA, "NVIDIA GeForce RTX 3070/PCIe/SSE2", null, true).allowed());
        assertTrue(GpuSupport.classifyGlContext(NVIDIA, "NVIDIA GeForce RTX 3070/PCIe/SSE2", "4.6.0", true).allowed());
    }

    @Test
    void anEmptyContextIsUnknown() {
        assertEquals(Status.UNKNOWN, GpuSupport.classifyGlContext(null, null, null, true).status());
        assertEquals(Status.UNKNOWN, GpuSupport.classifyGlContext("", " ", "", true).status());
    }

    @Test
    void windowsDriverVersionsDecodeToNvidiaReleases() {
        assertEquals(OptionalInt.of(61692), GpuSupport.nvidiaDriverFromWindowsVersion("32.0.16.1692"));
        assertEquals(OptionalInt.of(56094), GpuSupport.nvidiaDriverFromWindowsVersion("32.0.15.6094"));
        assertEquals(OptionalInt.of(53623), GpuSupport.nvidiaDriverFromWindowsVersion("31.0.15.3623"));
        assertEquals(OptionalInt.of(60012), GpuSupport.nvidiaDriverFromWindowsVersion("32.0.16.12"));
        assertEquals(OptionalInt.empty(), GpuSupport.nvidiaDriverFromWindowsVersion(""));
        assertEquals(OptionalInt.empty(), GpuSupport.nvidiaDriverFromWindowsVersion("32.0.16"));
        assertEquals(OptionalInt.empty(), GpuSupport.nvidiaDriverFromWindowsVersion("a.b.c.d"));
        assertEquals(OptionalInt.empty(), GpuSupport.nvidiaDriverFromWindowsVersion(null));
    }

    @Test
    void glVersionsDecodeToNvidiaReleases() {
        assertEquals(OptionalInt.of(61692), GpuSupport.nvidiaDriverFromGlVersion("4.6.0 NVIDIA 616.92"));
        assertEquals(OptionalInt.of(57250), GpuSupport.nvidiaDriverFromGlVersion("4.6.0 NVIDIA 572.5"));
        assertEquals(OptionalInt.empty(), GpuSupport.nvidiaDriverFromGlVersion("4.6.0 Core Profile Context 24.10.1"));
        assertEquals("616.92", GpuSupport.formatDriver(61692));
        assertEquals("572.05", GpuSupport.formatDriver(57205));
    }

    @Test
    void aHybridLaptopIsSupportedByItsRtxGpu() {
        GpuSupport.Verdict verdict = GpuSupport.classifyAdapters(List.of(
                new Adapter("AMD Radeon(TM) Graphics", "32.0.11034.2"),
                new Adapter("NVIDIA GeForce RTX 5070", "32.0.16.1692")), true);
        assertEquals(Status.SUPPORTED_NVIDIA, verdict.status());
        assertEquals("NVIDIA GeForce RTX 5070", verdict.detail());
    }

    @Test
    void theBestAdapterWins() {
        Adapter arc = new Adapter("Intel(R) Arc(TM) A770 Graphics", "32.0.101.6078");
        Adapter radeon = new Adapter("AMD Radeon RX 7800 XT", "32.0.12011.1036");
        Adapter rtx = new Adapter("NVIDIA GeForce RTX 3070", "32.0.16.1692");
        assertEquals(Status.SUPPORTED_NVIDIA,
                GpuSupport.classifyAdapters(List.of(arc, radeon, rtx), true).status());
        assertEquals(Status.EXPERIMENTAL_AMD, GpuSupport.classifyAdapters(List.of(arc, radeon), true).status());
        assertEquals(Status.EXPERIMENTAL_AMD, GpuSupport.classifyAdapters(List.of(radeon, arc), true).status());
        assertEquals(Status.EXPERIMENTAL_INTEL, GpuSupport.classifyAdapters(List.of(arc), true).status());
    }

    @Test
    void anOutdatedRtxDriverLosesToAnExperimentalGpu() {
        Adapter oldRtx = new Adapter("NVIDIA GeForce RTX 3080", "32.0.15.6094");
        Adapter radeon = new Adapter("AMD Radeon RX 6600", "32.0.12011.1036");
        assertEquals(Status.EXPERIMENTAL_AMD, GpuSupport.classifyAdapters(List.of(oldRtx, radeon), true).status());
        assertEquals(Status.DRIVER_TOO_OLD, GpuSupport.classifyAdapters(List.of(oldRtx, radeon), false).status());
    }

    @Test
    void experimentalAdaptersAreRefusedWhenNotAllowed() {
        GpuSupport.Verdict verdict = GpuSupport.classifyAdapters(List.of(
                new Adapter("AMD Radeon RX 9070 XT", "32.0.21001.9024")), false);
        assertEquals(Status.UNSUPPORTED, verdict.status());
        assertTrue(verdict.detail().contains("not allowed"), verdict.detail());
    }

    @Test
    void adaptersWithoutACapableGpuAreUnsupported() {
        GpuSupport.Verdict verdict = GpuSupport.classifyAdapters(List.of(
                new Adapter("AMD Radeon RX 5700 XT", "31.0.24027.1012"),
                new Adapter("AMD Radeon(TM) Graphics", "32.0.11034.2"),
                new Adapter("Microsoft Basic Display Adapter", "10.0.26100.1")), true);
        assertEquals(Status.UNSUPPORTED, verdict.status());
        assertTrue(verdict.detail().contains("AMD Radeon RX 5700 XT"));
        assertEquals(Status.UNSUPPORTED, GpuSupport.classifyAdapters(List.of(
                new Adapter("NVIDIA GeForce GTX 1070", "32.0.16.1692")), true).status());
    }

    @Test
    void aSupportedAdapterWithAnOldDriverIsDriverTooOld() {
        GpuSupport.Verdict verdict = GpuSupport.classifyAdapters(List.of(
                new Adapter("NVIDIA GeForce RTX 3080", "32.0.15.6094")), true);
        assertEquals(Status.DRIVER_TOO_OLD, verdict.status());
        assertTrue(verdict.detail().contains("560.94"), verdict.detail());
    }

    @Test
    void anUnreadableAdapterDriverDoesNotBlockASupportedGpu() {
        assertTrue(GpuSupport.classifyAdapters(List.of(new Adapter("NVIDIA GeForce RTX 3080", "")), true).allowed());
    }

    @Test
    void noAdaptersIsUnknown() {
        assertEquals(Status.UNKNOWN, GpuSupport.classifyAdapters(List.of(), true).status());
        assertEquals(Status.UNKNOWN, GpuSupport.classifyAdapters(null, true).status());
    }

    @Test
    void missingInteropExtensionsAreListed() {
        assertTrue(GpuSupport.missingInteropExtensions(GpuSupport.REQUIRED_INTEROP_EXTENSIONS).isEmpty());
        assertEquals(List.of("GL_EXT_memory_object_win32"),
                GpuSupport.missingInteropExtensions(List.of("GL_EXT_memory_object")));
        assertEquals(GpuSupport.REQUIRED_INTEROP_EXTENSIONS, GpuSupport.missingInteropExtensions(List.of()));
        assertEquals(GpuSupport.REQUIRED_INTEROP_EXTENSIONS, GpuSupport.missingInteropExtensions(null));
    }

    @Test
    void timelineSemaphoreSyncNeedsNvidiaExtensionAndIsNotForced() {
        List<String> nvidia = List.of("GL_EXT_memory_object", "GL_EXT_memory_object_win32",
                "GL_EXT_semaphore", "GL_EXT_semaphore_win32", "GL_NV_timeline_semaphore");
        List<String> amd = List.of("GL_EXT_memory_object", "GL_EXT_memory_object_win32",
                "GL_EXT_semaphore", "GL_EXT_semaphore_win32");
        assertTrue(GpuSupport.glSemaphoreSync(nvidia, false));
        assertFalse(GpuSupport.glSemaphoreSync(nvidia, true));
        assertFalse(GpuSupport.glSemaphoreSync(amd, false));
        assertFalse(GpuSupport.glSemaphoreSync(null, false));
        assertTrue(GpuSupport.missingInteropExtensions(amd).isEmpty());
    }

    @Test
    void adapterQueryOutputParses() {
        List<Adapter> adapters = GpuSupport.parseAdapterLines(
                "NVIDIA GeForce RTX 4070|32.0.16.1692\r\n\r\nIntel(R) UHD Graphics 770|31.0.101.5186\nOddAdapter\n|\n");
        assertEquals(List.of(
                new Adapter("NVIDIA GeForce RTX 4070", "32.0.16.1692"),
                new Adapter("Intel(R) UHD Graphics 770", "31.0.101.5186"),
                new Adapter("OddAdapter", "")), adapters);
        assertTrue(GpuSupport.parseAdapterLines(null).isEmpty());
    }

    @Test
    void registryQueryOutputParses() {
        String key = "HKEY_LOCAL_MACHINE\\SYSTEM\\CurrentControlSet\\Control\\Class\\{4d36e968-e325-11ce-bfc1-08002be10318}";
        String output = "\r\n" + key + "\r\n"
                + "    Class    REG_SZ    Display\r\n"
                + "\r\n" + key + "\\0000\r\n"
                + "    DriverDesc    REG_SZ    Parsec Virtual Display Adapter\r\n"
                + "    DriverVersion    REG_SZ    0.45.0.0\r\n"
                + "\r\n" + key + "\\0000\\VolatileSettings\r\n"
                + "    DriverDesc    REG_SZ    Not An Adapter\r\n"
                + "\r\n" + key + "\\0001\r\n"
                + "    DriverDate    REG_SZ    3-14-2025\r\n"
                + "    DriverDesc    REG_SZ    AMD Radeon(TM) Graphics\r\n"
                + "    DriverVersion    REG_SZ    32.0.11034.2\r\n"
                + "    HardwareInformation.AdapterString    REG_BINARY    41004D00\r\n"
                + "\r\n" + key + "\\0001\\Settings\r\n"
                + "\r\n" + key + "\\0002\r\n"
                + "    DriverDesc    REG_SZ    NVIDIA GeForce RTX 5070\r\n"
                + "    DriverVersion    REG_SZ    32.0.16.1692\r\n"
                + "    EmptyValue    REG_SZ\r\n"
                + "\r\n" + key + "\\Properties\r\n";
        List<Adapter> adapters = GpuSupport.parseRegistryQuery(output);
        assertEquals(List.of(
                new Adapter("Parsec Virtual Display Adapter", "0.45.0.0"),
                new Adapter("AMD Radeon(TM) Graphics", "32.0.11034.2"),
                new Adapter("NVIDIA GeForce RTX 5070", "32.0.16.1692")), adapters);
        assertEquals(Status.SUPPORTED_NVIDIA, GpuSupport.classifyAdapters(adapters, true).status());
        assertTrue(GpuSupport.parseRegistryQuery(null).isEmpty());
        assertTrue(GpuSupport.parseRegistryQuery("").isEmpty());
    }

    @Test
    void registryQueryReadsVideoMemoryPreferringTheSixtyFourBitValue() {
        String key = "HKEY_LOCAL_MACHINE\\SYSTEM\\CurrentControlSet\\Control\\Class\\"
                + "{4d36e968-e325-11ce-bfc1-08002be10318}";
        String output = key + "\\0001\r\n"
                + "    HardwareInformation.MemorySize    REG_DWORD    0x20000000\r\n"
                + "    HardwareInformation.qwMemorySize    REG_QWORD    0x20000000\r\n"
                + "    DriverDesc    REG_SZ    AMD Radeon(TM) Graphics\r\n"
                + "\r\n" + key + "\\0002\r\n"
                + "    DriverDesc    REG_SZ    NVIDIA GeForce RTX 5070\r\n"
                + "    HardwareInformation.qwMemorySize    REG_QWORD    0x2fc300000\r\n"
                + "    HardwareInformation.MemorySize    REG_DWORD    0xfff00000\r\n"
                + "\r\n" + key + "\\0003\r\n"
                + "    DriverDesc    REG_SZ    NVIDIA GeForce RTX 3050\r\n"
                + "    HardwareInformation.MemorySize    REG_BINARY    00000080\r\n"
                + "\r\n" + key + "\\0004\r\n"
                + "    DriverDesc    REG_SZ    Microsoft Remote Display Adapter\r\n";
        assertEquals(List.of(
                new Adapter("AMD Radeon(TM) Graphics", "", 0x20000000L),
                new Adapter("NVIDIA GeForce RTX 5070", "", 0x2fc300000L),
                new Adapter("NVIDIA GeForce RTX 3050", "", 0x80000000L),
                new Adapter("Microsoft Remote Display Adapter", "", 0L)),
                GpuSupport.parseRegistryQuery(output));
    }

    @Test
    void registryNumbersRejectWhatTheyCannotRead() {
        assertEquals(0L, GpuSupport.parseRegistryNumber("REG_SZ", "12"));
        assertEquals(0L, GpuSupport.parseRegistryNumber("REG_QWORD", "0xnothex"));
        assertEquals(0L, GpuSupport.parseRegistryNumber("REG_BINARY", "123"));
        assertEquals(0x0100L, GpuSupport.parseRegistryNumber("REG_BINARY", "0001"));
    }

    @Test
    void anUnansweredAdapterQueryNeverRulesOutTheMissingCard() {
        Adapter integrated = new Adapter("AMD Radeon(TM) Graphics", "32.0.11034.2");
        Adapter virtual = new Adapter("Parsec Virtual Display Adapter", "0.45.0.0");
        Adapter rtx = new Adapter("NVIDIA GeForce RTX 5070", "32.0.16.2147");
        List<Adapter> withoutRtx = List.of(virtual, integrated);

        assertEquals(Status.UNKNOWN,
                GpuSupport.classifyAdapters(GpuSupport.trustedAdapters(withoutRtx, false), true).status());
        assertEquals(withoutRtx, GpuSupport.trustedAdapters(withoutRtx, true));
        assertEquals(List.of(virtual, rtx), GpuSupport.trustedAdapters(List.of(virtual, rtx), false));
    }
}
