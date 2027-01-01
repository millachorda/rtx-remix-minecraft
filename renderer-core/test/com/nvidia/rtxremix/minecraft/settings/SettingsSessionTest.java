/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SettingsSessionTest {

    private final SettingsFixture game = new SettingsFixture("en_us");
    private final SettingsSession session = new SettingsSession(game.settings, game);

    private void set(String id, Object value) {
        session.set(game.settings.byId(id), value, game.now);
    }

    private Map<String, Object> values() {
        Map<String, Object> values = new HashMap<>();
        game.settings.all().forEach(setting -> values.put(setting.id(), setting.get()));
        return values;
    }

    @Test
    void choosingAProfileThenUndoRestoresEveryValue() {
        Map<String, Object> before = values();
        set("performance.profile", PerformanceProfile.LOW.ordinal());
        assertEquals(3, game.live.get("quality.graphicsPreset"));
        assertTrue(session.isChanged());
        session.undo();
        assertEquals(before, values());
        assertFalse(session.isChanged());
    }

    @Test
    void aHandEditMakesTheProfileCustomAndUndoTakesThatBack() {
        Map<String, Object> before = values();
        set("light.reach", 64);
        assertEquals(PerformanceProfile.CUSTOM, game.profiles.selected());
        session.undo();
        assertEquals(before, values());
        assertEquals(PerformanceProfile.AUTO, game.profiles.selected());
    }

    @Test
    void undoFromAProfileReturnsToCustomValues() {
        set("light.reach", 64);
        session.apply();
        Map<String, Object> before = values();
        set("performance.profile", PerformanceProfile.HIGH.ordinal());
        assertEquals(128, game.live.get("light.reach"));
        session.undo();
        assertEquals(before, values());
        assertEquals(PerformanceProfile.CUSTOM, game.profiles.selected());
    }

    @Test
    void undoGoesBackToTheLastApplyAndWritesOnlyWhatChanged() {
        set("sky.moonIntensity", 2.0);
        session.apply();
        assertEquals(List.of("write sky.moonIntensity", "save"), game.calls);
        set("sky.moonIntensity", 3.0);
        game.calls.clear();
        session.undo();
        // A needless write would override the gameplay profiles of the image settings.
        assertEquals(List.of("write sky.moonIntensity"), game.calls);
        assertEquals(2.0, game.live.get("sky.moonIntensity"));
    }

    @Test
    void expensiveChangesWaitUntilTheControlRests() {
        set("dlss.quality", 0);
        assertEquals(0, session.value(game.settings.byId("dlss.quality")));
        assertEquals(3, game.settings.byId("dlss.quality").get());
        assertTrue(session.isChanged());
        game.now += 1_000_000_000L;
        session.tick(game.now, true);
        assertEquals(3, game.settings.byId("dlss.quality").get(), "still dragging");
        session.tick(game.now, false);
        assertEquals(0, game.settings.byId("dlss.quality").get());
    }

    @Test
    void blockLightsRebuildTheTerrainOncePerRestAndAgainOnUndo() {
        String torch = game.settings.group(SettingGroup.BLOCK_LIGHTS).get(0).id();
        set(torch, 2.0);
        set(torch, 3.0);
        session.settle();
        session.settle();
        assertEquals(List.of("rebuild true"), game.calls);
        session.undo();
        assertEquals(List.of("rebuild true", "rebuild true"), game.calls);
        assertEquals(1.0, game.live.get(torch));
        set("materials.terrainEmissionMultiplier", 2.0);
        session.settle();
        assertEquals("rebuild false", game.calls.get(game.calls.size() - 1));
    }

    @Test
    void resettingAPageEndsOnTheAutoBundleAndCanBeUndone() {
        set("performance.profile", PerformanceProfile.LOW.ordinal());
        set("sky.moonIntensity", 4.0);
        session.apply();
        Map<String, Object> before = values();
        session.reset(List.of(game.settings.byId("performance.profile"), game.settings.byId("light.reach")));
        assertEquals(PerformanceProfile.AUTO, game.profiles.selected());
        assertEquals(PerformanceProfile.ULTRA.bundle().get("light.reach"), game.live.get("light.reach"));
        assertEquals(4.0, game.live.get("sky.moonIntensity"), "another page");
        session.undo();
        assertEquals(before, values());
    }
}
