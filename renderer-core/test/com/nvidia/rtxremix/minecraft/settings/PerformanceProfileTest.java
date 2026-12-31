/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.core.GpuSupport;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonRings;
import com.nvidia.rtxremix.minecraft.terrain.ChunkManager;
import com.nvidia.rtxremix.minecraft.terrain.FarTerrainZone;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PerformanceProfileTest {

    private static final long GIB = 1024L * 1024L * 1024L;
    private static final List<PerformanceProfile> TIERS = List.of(
            PerformanceProfile.LOW, PerformanceProfile.MEDIUM,
            PerformanceProfile.HIGH, PerformanceProfile.ULTRA);

    // --- Auto mapping ---

    @ParameterizedTest
    @CsvSource({
        "NVIDIA GeForce RTX 2050, LOW",
        "NVIDIA GeForce RTX 3050, LOW",
        "NVIDIA GeForce RTX 3060, LOW",
        "NVIDIA GeForce RTX 3060/PCIe/SSE2, LOW",
        "NVIDIA GeForce RTX 3070 Laptop GPU, LOW",
        "NVIDIA GeForce RTX 3080 Laptop GPU, LOW",
        "NVIDIA GeForce RTX 4050 Laptop GPU, LOW",
        "NVIDIA GeForce RTX 3060 Ti, MEDIUM",
        "NVIDIA GeForce RTX 3060TI, MEDIUM",
        "NVIDIA GeForce RTX 3070, MEDIUM",
        "NVIDIA GeForce RTX 3070 Ti, MEDIUM",
        "NVIDIA GeForce RTX 4060, MEDIUM",
        "NVIDIA GeForce RTX 4060 Ti, MEDIUM",
        "NVIDIA GeForce RTX 4060 Laptop GPU, MEDIUM",
        "NVIDIA GeForce RTX 4070 Laptop GPU, MEDIUM",
        "NVIDIA GeForce RTX 5050, MEDIUM",
        "NVIDIA GeForce RTX 5070 Laptop GPU, MEDIUM",
        "NVIDIA RTX A4000, MEDIUM",
        "NVIDIA RTX PRO 6000 Blackwell Workstation Edition, MEDIUM",
        "NVIDIA RTX 2000 Ada Generation, MEDIUM",
        "NVIDIA GeForce RTX 3080, HIGH",
        "NVIDIA GeForce RTX 3090 Ti, HIGH",
        "NVIDIA GeForce RTX 4070, HIGH",
        "NVIDIA GeForce RTX 4070 SUPER, HIGH",
        "NVIDIA GeForce RTX 4070 Ti SUPER, HIGH",
        "NVIDIA GeForce RTX 4080 Laptop GPU, HIGH",
        "NVIDIA GeForce RTX 5060, HIGH",
        "NVIDIA GeForce RTX 5060 Ti, HIGH",
        "NVIDIA GeForce RTX 5070, HIGH",
        "NVIDIA GeForce RTX 5070 Ti, HIGH",
        "NVIDIA GeForce RTX 5070 Ti Laptop GPU, HIGH",
        "NVIDIA GeForce RTX 4080, ULTRA",
        "NVIDIA GeForce RTX 4080 SUPER, ULTRA",
        "NVIDIA GeForce RTX 4090, ULTRA",
        "NVIDIA GeForce RTX 5080, ULTRA",
        "NVIDIA GeForce RTX 5090, ULTRA",
        "AMD Radeon RX 7900 XTX, LOW",
        "Intel(R) Arc(TM) A770 Graphics, LOW",
    })
    void modelsMapToTheirTier(String name, PerformanceProfile expected) {
        assertEquals(expected, PerformanceProfile.forModel(name), name);
    }

    @Test
    void unknownNamesAreMedium() {
        assertEquals(PerformanceProfile.MEDIUM, PerformanceProfile.forModel(null));
        assertEquals(PerformanceProfile.MEDIUM, PerformanceProfile.forModel(""));
        assertEquals(PerformanceProfile.MEDIUM, PerformanceProfile.forModel("GPU check skipped"));
    }

    @Test
    void littleVideoMemoryIsLowWhateverTheModel() {
        assertEquals(PerformanceProfile.LOW, PerformanceProfile.autoFor(
                "NVIDIA GeForce RTX 4090", 6 * GIB, GpuSupport.Tier.NVIDIA));
        // An 8 GB card that reports a little under 8 GiB still counts as 8.
        assertEquals(PerformanceProfile.MEDIUM, PerformanceProfile.autoFor(
                "NVIDIA GeForce RTX 4060", 8 * GIB - 64L * 1024 * 1024, GpuSupport.Tier.NVIDIA));
        assertEquals(PerformanceProfile.ULTRA, PerformanceProfile.autoFor(
                "NVIDIA GeForce RTX 5090", 0L, GpuSupport.Tier.NVIDIA));
        assertEquals(PerformanceProfile.HIGH, PerformanceProfile.autoFor(
                "NVIDIA GeForce RTX 5070", 0x2fc300000L, null));
    }

    @Test
    void experimentalTiersAreLow() {
        assertEquals(PerformanceProfile.LOW, PerformanceProfile.autoFor(
                "AMD Radeon RX 9070 XT", 16 * GIB, GpuSupport.Tier.EXPERIMENTAL_AMD));
        assertEquals(PerformanceProfile.LOW, PerformanceProfile.autoFor(
                "Intel(R) Arc(TM) B580 Graphics", 12 * GIB, GpuSupport.Tier.EXPERIMENTAL_INTEL));
    }

    // --- Bundles ---

    @Test
    void onlyTheFourTiersCarryBundles() {
        for (PerformanceProfile profile : PerformanceProfile.values()) {
            assertEquals(TIERS.contains(profile), profile.concrete(), profile.name());
            assertEquals(TIERS.contains(profile), !profile.bundle().isEmpty(), profile.name());
        }
    }

    @Test
    void persistedOrdinalsAreStable() {
        assertEquals(0, PerformanceProfile.AUTO.ordinal());
        assertEquals(5, PerformanceProfile.CUSTOM.ordinal());
        assertEquals(PerformanceProfile.AUTO, PerformanceProfile.fromOrdinal(99));
        assertEquals(PerformanceProfile.HIGH, PerformanceProfile.fromOrdinal(3));
    }

    @Test
    void bundleValuesStayInsideTheirSettingsRanges() {
        for (PerformanceProfile tier : TIERS) {
            Map<String, Object> b = tier.bundle();
            assertBetween(b, PerformanceProfile.GRAPHICS_PRESET_ID, 0, 3);
            assertBetween(b, PerformanceProfile.DLSS_QUALITY_ID, 0, 3);
            assertBetween(b, PerformanceProfile.GENERATED_FRAMES_ID, 1, 5);
            assertBetween(b, PerformanceProfile.REFLEX_ID, 0, 2);
            assertBetween(b, PerformanceProfile.FULL_DETAIL_ID,
                    FarTerrainZone.MIN_FULL_DETAIL_CHUNKS, FarTerrainZone.MAX_FULL_DETAIL_CHUNKS);
            assertBetween(b, PerformanceProfile.EXTENDED_HORIZON_ID, 0, HorizonRings.MAX_RADIUS_CHUNKS);
            assertBetween(b, PerformanceProfile.LIGHT_DISTANCE_ID, 0, 32);
            assertBetween(b, PerformanceProfile.ENTITY_DISTANCE_ID, 0, 32);
            assertBetween(b, PerformanceProfile.LIGHT_REACH_ID,
                    ChunkManager.MIN_LIGHT_REACH_BLOCKS, ChunkManager.MAX_LIGHT_REACH_BLOCKS);
            assertEquals(Boolean.TRUE, b.get(PerformanceProfile.FRAME_GENERATION_ID));
            assertEquals(Boolean.TRUE, b.get(PerformanceProfile.FAR_LOD_ID));
            assertEquals(Boolean.TRUE, b.get(PerformanceProfile.OCCLUSION_CULL_ID));
            assertEquals(PerformanceProfile.GRAPHICS_PRESET_ID, b.keySet().iterator().next(),
                    "the graphics preset is written before the options Remix derives from it");
        }
    }

    @Test
    void tiersScaleUpFromLowToUltra() {
        int previousPreset = Integer.MAX_VALUE;
        int previousDlss = -1;
        int previousDetail = 0;
        int previousHorizon = -1;
        int previousReach = 0;
        for (PerformanceProfile tier : TIERS) {
            Map<String, Object> b = tier.bundle();
            assertTrue((Integer) b.get(PerformanceProfile.GRAPHICS_PRESET_ID) < previousPreset);
            assertTrue((Integer) b.get(PerformanceProfile.DLSS_QUALITY_ID) > previousDlss);
            assertTrue((Integer) b.get(PerformanceProfile.FULL_DETAIL_ID) > previousDetail);
            assertTrue((Integer) b.get(PerformanceProfile.EXTENDED_HORIZON_ID) > previousHorizon);
            assertTrue((Integer) b.get(PerformanceProfile.LIGHT_REACH_ID) > previousReach);
            previousPreset = (Integer) b.get(PerformanceProfile.GRAPHICS_PRESET_ID);
            previousDlss = (Integer) b.get(PerformanceProfile.DLSS_QUALITY_ID);
            previousDetail = (Integer) b.get(PerformanceProfile.FULL_DETAIL_ID);
            previousHorizon = (Integer) b.get(PerformanceProfile.EXTENDED_HORIZON_ID);
            previousReach = (Integer) b.get(PerformanceProfile.LIGHT_REACH_ID);
        }
    }

    @Test
    void lowIsTheCheapBundle() {
        Map<String, Object> low = PerformanceProfile.LOW.bundle();
        assertEquals(PerformanceProfile.REMIX_PRESET_LOW, low.get(PerformanceProfile.GRAPHICS_PRESET_ID));
        assertEquals(PerformanceProfile.DLSS_ULTRA_PERFORMANCE, low.get(PerformanceProfile.DLSS_QUALITY_ID));
        assertEquals(1, low.get(PerformanceProfile.GENERATED_FRAMES_ID));
        assertEquals(2, low.get(PerformanceProfile.REFLEX_ID));
        assertEquals(6, low.get(PerformanceProfile.FULL_DETAIL_ID));
        assertEquals(0, low.get(PerformanceProfile.EXTENDED_HORIZON_ID));
        assertEquals(Boolean.FALSE, low.get(PerformanceProfile.PROCEDURAL_CLOUDS_ID));
        Map<String, Object> ultra = PerformanceProfile.ULTRA.bundle();
        assertEquals(PerformanceProfile.REMIX_PRESET_ULTRA, ultra.get(PerformanceProfile.GRAPHICS_PRESET_ID));
        assertEquals(PerformanceProfile.DLSS_QUALITY, ultra.get(PerformanceProfile.DLSS_QUALITY_ID));
        assertEquals(64, ultra.get(PerformanceProfile.EXTENDED_HORIZON_ID));
        assertFalse(ultra.containsKey(PerformanceProfile.PROCEDURAL_CLOUDS_ID));
    }

    @Test
    void lowMemoryBudgetsAreBelowTheShippedDefaults() {
        Map<String, String> memory = PerformanceProfile.LOW_MEMORY_PROPERTIES;
        assertTrue(Long.parseLong(memory.get("rtxremix.directBufferPool.maxBytes")) < 256L << 20);
        assertTrue(Long.parseLong(memory.get("rtxremix.blockDataQueue.maxPendingBytes")) < 128L << 20);
        assertTrue(Long.parseLong(memory.get("rtxremix.chunk.maxPendingMeshBytes")) < 256L << 20);
        assertTrue(Long.parseLong(memory.get("rtxremix.chunk.meshRetireSoftBytes"))
                < Long.parseLong(memory.get("rtxremix.chunk.meshRetireHardBytes")));
        for (String key : memory.keySet()) {
            assertTrue(key.startsWith("rtxremix."), key);
        }
    }

    // --- Controller ---

    /** A registry holding every bundled setting, with apply counts. */
    private static final class Fixture {
        final Map<String, Object> live = new HashMap<>();
        final Map<String, AtomicInteger> writes = new HashMap<>();
        final PerformanceProfiles profiles;
        final RtxSettings settings;
        final RtxSetting<Integer> sky;

        Fixture(PerformanceProfile auto, boolean withDlss) {
            this(auto, withDlss, false);
        }

        Fixture(PerformanceProfile auto, boolean withDlss, boolean otherHorizon) {
            profiles = new PerformanceProfiles(() -> auto, () -> otherHorizon);
            List<RtxSetting<?>> list = new ArrayList<>();
            list.add(profiles.setting());
            intSetting(list, PerformanceProfile.GRAPHICS_PRESET_ID, SettingGroup.PERFORMANCE_PROFILE, 0, 3, 1);
            intSetting(list, PerformanceProfile.LIGHT_DISTANCE_ID, SettingGroup.RENDER_DISTANCE, 0, 32, 8);
            intSetting(list, PerformanceProfile.ENTITY_DISTANCE_ID, SettingGroup.RENDER_DISTANCE, 0, 32, 7);
            intSetting(list, PerformanceProfile.LIGHT_REACH_ID, SettingGroup.RENDER_DISTANCE, 16, 256, 128);
            boolSetting(list, PerformanceProfile.OCCLUSION_CULL_ID, SettingGroup.TERRAIN_DETAIL, true);
            boolSetting(list, PerformanceProfile.FAR_LOD_ID, SettingGroup.TERRAIN_DETAIL, true);
            intSetting(list, PerformanceProfile.FULL_DETAIL_ID, SettingGroup.TERRAIN_DETAIL, 4, 32, 8);
            intSetting(list, PerformanceProfile.EXTENDED_HORIZON_ID, SettingGroup.TERRAIN_DETAIL, 0, 128, 64);
            if (withDlss) {
                intSetting(list, PerformanceProfile.DLSS_QUALITY_ID, SettingGroup.UPSCALING, 0, 3, 2);
                boolSetting(list, PerformanceProfile.FRAME_GENERATION_ID, SettingGroup.UPSCALING, true);
                intSetting(list, PerformanceProfile.GENERATED_FRAMES_ID, SettingGroup.UPSCALING, 1, 5, 2);
                intSetting(list, PerformanceProfile.REFLEX_ID, SettingGroup.UPSCALING, 0, 2, 2);
            }
            boolSetting(list, PerformanceProfile.PROCEDURAL_CLOUDS_ID, SettingGroup.CLOUDS, false);
            sky = intSetting(list, "sky.thing", SettingGroup.SKY, 0, 10, 5);
            settings = new RtxSettings(list);
            settings.attach(profiles);
        }

        private RtxSetting<Integer> intSetting(List<RtxSetting<?>> list, String id, SettingGroup group,
                int min, int max, int def) {
            live.put(id, def);
            writes.put(id, new AtomicInteger());
            RtxSetting<Integer> s = RtxSetting.ofInt(id, group, "l." + id, "t." + id, min, max, def,
                    () -> (Integer) live.get(id),
                    v -> {
                        live.put(id, v);
                        writes.get(id).incrementAndGet();
                    });
            list.add(s);
            return s;
        }

        private void boolSetting(List<RtxSetting<?>> list, String id, SettingGroup group, boolean def) {
            live.put(id, def);
            writes.put(id, new AtomicInteger());
            list.add(RtxSetting.ofBool(id, group, "l." + id, "t." + id, def,
                    () -> (Boolean) live.get(id),
                    v -> {
                        live.put(id, v);
                        writes.get(id).incrementAndGet();
                    }));
        }

        @SuppressWarnings("unchecked")
        <T> RtxSetting<T> setting(String id) {
            return (RtxSetting<T>) settings.byId(id);
        }

        void selectFromMenu(PerformanceProfile profile) {
            this.<Integer>setting(PerformanceProfile.SETTING_ID).apply(profile.ordinal());
        }

        int totalWrites() {
            return writes.values().stream().mapToInt(AtomicInteger::get).sum();
        }
    }

    @Test
    void selectingAProfileAppliesItsWholeBundleOnce() {
        Fixture f = new Fixture(PerformanceProfile.HIGH, true);
        f.selectFromMenu(PerformanceProfile.LOW);

        assertEquals(PerformanceProfile.LOW, f.profiles.selected());
        for (Map.Entry<String, Object> entry : PerformanceProfile.LOW.bundle().entrySet()) {
            assertEquals(entry.getValue(), f.live.get(entry.getKey()), entry.getKey());
            assertTrue(f.writes.get(entry.getKey()).get() <= 1, entry.getKey() + " written more than once");
        }
        int afterFirst = f.totalWrites();
        f.selectFromMenu(PerformanceProfile.LOW);
        assertEquals(afterFirst, f.totalWrites(), "re-selecting writes nothing that is already live");
    }

    @Test
    void autoAppliesTheResolvedTier() {
        Fixture f = new Fixture(PerformanceProfile.MEDIUM, true);
        f.selectFromMenu(PerformanceProfile.ULTRA);
        f.selectFromMenu(PerformanceProfile.AUTO);
        assertEquals(PerformanceProfile.AUTO, f.profiles.selected());
        assertEquals(PerformanceProfile.MEDIUM, f.profiles.effective());
        assertEquals(PerformanceProfile.MEDIUM.bundle().get(PerformanceProfile.FULL_DETAIL_ID),
                f.live.get(PerformanceProfile.FULL_DETAIL_ID));
    }

    @Test
    void aHandEditToABundledSettingMakesTheProfileCustom() {
        Fixture f = new Fixture(PerformanceProfile.HIGH, true);
        f.selectFromMenu(PerformanceProfile.MEDIUM);

        f.<Integer>setting(PerformanceProfile.FULL_DETAIL_ID).apply(8);
        assertEquals(PerformanceProfile.MEDIUM, f.profiles.selected(), "the bundled value keeps the profile");

        f.sky.apply(9);
        assertEquals(PerformanceProfile.MEDIUM, f.profiles.selected(), "an unbundled setting keeps the profile");

        f.<Boolean>setting(PerformanceProfile.PROCEDURAL_CLOUDS_ID).apply(true);
        assertEquals(PerformanceProfile.MEDIUM, f.profiles.selected(), "Medium leaves the cloud style alone");

        f.<Integer>setting(PerformanceProfile.FULL_DETAIL_ID).apply(20);
        assertEquals(PerformanceProfile.CUSTOM, f.profiles.selected());
        assertEquals(20, f.live.get(PerformanceProfile.FULL_DETAIL_ID));

        int writes = f.totalWrites();
        f.<Integer>setting(PerformanceProfile.FULL_DETAIL_ID).apply(21);
        assertEquals(writes + 1, f.totalWrites(), "Custom applies no bundle");
    }

    @Test
    void besideAnotherHorizonModTheExtendedHorizonStaysOffUntilThePlayerTurnsItOn() {
        Fixture f = new Fixture(PerformanceProfile.HIGH, true, true);
        f.profiles.select(PerformanceProfile.AUTO);
        assertEquals(0, f.live.get(PerformanceProfile.EXTENDED_HORIZON_ID));
        assertEquals(12, f.live.get(PerformanceProfile.FULL_DETAIL_ID), "the rest of the tier applies");
        f.<Integer>setting(PerformanceProfile.EXTENDED_HORIZON_ID).apply(48);
        assertEquals(48, f.live.get(PerformanceProfile.EXTENDED_HORIZON_ID));
        assertEquals(PerformanceProfile.CUSTOM, f.profiles.selected(), "so nothing turns it off again");
    }

    @Test
    void lowForcesClassicClouds() {
        Fixture f = new Fixture(PerformanceProfile.HIGH, true);
        f.<Boolean>setting(PerformanceProfile.PROCEDURAL_CLOUDS_ID).apply(true);
        f.selectFromMenu(PerformanceProfile.LOW);
        assertEquals(false, f.live.get(PerformanceProfile.PROCEDURAL_CLOUDS_ID));
        f.<Boolean>setting(PerformanceProfile.PROCEDURAL_CLOUDS_ID).apply(true);
        assertEquals(PerformanceProfile.CUSTOM, f.profiles.selected());
    }

    @Test
    void missingSettingsAreSkipped() {
        Fixture f = new Fixture(PerformanceProfile.HIGH, false);
        f.selectFromMenu(PerformanceProfile.LOW);
        assertEquals(PerformanceProfile.LOW, f.profiles.selected());
        assertEquals(3, f.live.get(PerformanceProfile.GRAPHICS_PRESET_ID));
        assertFalse(f.live.containsKey(PerformanceProfile.DLSS_QUALITY_ID));
    }

    @Test
    void loadingSavedValuesNeverTurnsTheProfileCustomAndReappliesIt() {
        Fixture f = new Fixture(PerformanceProfile.LOW, true);
        f.profiles.beginLoad();
        // Saved on a stronger GPU under Auto: the new GPU's Auto tier wins.
        f.<Integer>setting(PerformanceProfile.FULL_DETAIL_ID).apply(16);
        f.<Integer>setting(PerformanceProfile.EXTENDED_HORIZON_ID).apply(64);
        assertEquals(PerformanceProfile.AUTO, f.profiles.selected());
        f.profiles.endLoad();
        assertEquals(PerformanceProfile.AUTO, f.profiles.selected());
        assertEquals(6, f.live.get(PerformanceProfile.FULL_DETAIL_ID));
        assertEquals(0, f.live.get(PerformanceProfile.EXTENDED_HORIZON_ID));
    }

    @Test
    void aSavedCustomProfileKeepsItsValues() {
        Fixture f = new Fixture(PerformanceProfile.LOW, true);
        f.profiles.beginLoad();
        f.selectFromMenu(PerformanceProfile.CUSTOM);
        f.<Integer>setting(PerformanceProfile.FULL_DETAIL_ID).apply(24);
        f.profiles.endLoad();
        assertEquals(PerformanceProfile.CUSTOM, f.profiles.selected());
        assertEquals(24, f.live.get(PerformanceProfile.FULL_DETAIL_ID));
    }

    @Test
    void savedProfileRoundTripsThroughTheStore(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        java.nio.file.Path file = dir.resolve("rtxremix.json");
        Fixture saved = new Fixture(PerformanceProfile.HIGH, true);
        saved.selectFromMenu(PerformanceProfile.LOW);
        new RtxSettingsStore(file).save(saved.settings);
        assertEquals(PerformanceProfile.LOW.ordinal(),
                RtxSettingsStore.peekInt(file, PerformanceProfile.SETTING_ID).getAsInt());

        Fixture loaded = new Fixture(PerformanceProfile.HIGH, true);
        loaded.profiles.beginLoad();
        new RtxSettingsStore(file).load(loaded.settings);
        loaded.profiles.endLoad();
        assertEquals(PerformanceProfile.LOW, loaded.profiles.selected());
        for (Map.Entry<String, Object> entry : PerformanceProfile.LOW.bundle().entrySet()) {
            assertEquals(entry.getValue(), loaded.live.get(entry.getKey()), entry.getKey());
        }
        assertTrue(RtxSettingsStore.peekInt(dir.resolve("missing.json"), PerformanceProfile.SETTING_ID).isEmpty());
    }

    @Test
    void resetAllEndsOnTheAutoBundle() {
        Fixture f = new Fixture(PerformanceProfile.MEDIUM, true);
        f.selectFromMenu(PerformanceProfile.ULTRA);
        f.<Integer>setting(PerformanceProfile.LIGHT_REACH_ID).apply(250);
        f.sky.apply(1);
        assertEquals(PerformanceProfile.CUSTOM, f.profiles.selected());

        f.settings.resetAll();

        assertEquals(PerformanceProfile.AUTO, f.profiles.selected());
        assertEquals(5, f.sky.get());
        for (Map.Entry<String, Object> entry : PerformanceProfile.MEDIUM.bundle().entrySet()) {
            if (f.live.containsKey(entry.getKey())) {
                assertEquals(entry.getValue(), f.live.get(entry.getKey()), entry.getKey());
            }
        }
    }

    @Test
    void resettingThePerformanceGroupsWithTheProfileLastEndsOnAuto() {
        Fixture f = new Fixture(PerformanceProfile.LOW, true);
        f.selectFromMenu(PerformanceProfile.HIGH);
        f.settings.resetGroup(SettingGroup.TERRAIN_DETAIL);
        f.settings.resetGroup(SettingGroup.PERFORMANCE_PROFILE);
        assertEquals(PerformanceProfile.AUTO, f.profiles.selected());
        assertEquals(6, f.live.get(PerformanceProfile.FULL_DETAIL_ID));
    }

    private static void assertBetween(Map<String, Object> bundle, String id, int min, int max) {
        int value = (Integer) bundle.get(id);
        assertTrue(value >= min && value <= max, id + " = " + value + " outside [" + min + ", " + max + "]");
    }
}
