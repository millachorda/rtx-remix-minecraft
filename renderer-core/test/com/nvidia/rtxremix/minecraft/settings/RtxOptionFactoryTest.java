/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RtxOptionFactoryTest {

    private final SettingsFixture game = new SettingsFixture("en_us");

    private String text(String id, Object value) {
        return RtxOptionFactory.valueText(game, game.settings.byId(id), value);
    }

    private double progress(String id, Object value) {
        return RtxOptionFactory.progress(game.settings.byId(id), value);
    }

    private Object at(String id, double progress) {
        return RtxOptionFactory.valueAt(game.settings.byId(id), progress);
    }

    private Object step(String id, Object value, int direction) {
        return RtxOptionFactory.step(game.settings.byId(id), value, direction);
    }

    @Test
    void valuesReadAsWords() {
        assertEquals("Procedural", text("clouds.procedural", true));
        assertEquals("Classic", text("clouds.procedural", false));
        assertEquals("Auto", text("dist.entity", 0));
        assertEquals("7", text("dist.entity", 7));
        assertEquals("0", text("light.reach", 0));
        assertEquals("Unlimited", text("framerate.unfocused", 260));
        assertEquals("120 fps", text("framerate.unfocused", 120));
        assertEquals("Off", text("materials.terrainEmissionMultiplier", 0.0));
        assertEquals("1.50×", text("materials.terrainEmissionMultiplier", 1.5));
        assertEquals("Low", text("quality.graphicsPreset", 3));
        assertEquals("On + Boost", text("dlss.reflex", 2));
    }

    @Test
    void autoSitsPastTheLongestDistance() {
        assertEquals(1.0, progress("dist.light", 0));
        assertEquals(0, at("dist.light", 1.0));
        assertEquals(32, at("dist.light", 31 / 32.0));
        assertEquals(1, at("dist.light", 0.0));
        // Out of range clamps, so a stale value stays on the slider.
        assertEquals(1.0, progress("dist.light", 104));
    }

    @Test
    void multipliersBalanceTheRangesAroundOne() {
        assertEquals(0.51, progress("sky.sunIntensity", 1.0), 1.0e-9);
        assertEquals(0.52, progress("materials.terrainEmissionMultiplier", 1.0), 1.0e-9);
        assertEquals(1.0, (Double) at("sky.sunIntensity", 0.51), 1.0e-9);
        assertEquals(0.0, at("sky.sunIntensity", 0.0));
        assertEquals(50.0, (Double) at("materials.terrainEmissionMultiplier", 1.0), 1.0e-9);
        assertEquals(0.25, progress("sky.nightAmbient", 2.5), 1.0e-9);
    }

    @Test
    void everySliderRunsEndToEndByKeyboardInBothDirections() {
        for (RtxSetting<?> setting : game.settings.all()) {
            if (RtxOptionFactory.control(setting) != RtxOptionFactory.Control.SLIDER) {
                continue;
            }
            for (int direction : new int[] {-1, 1}) {
                Object value = setting.defaultValue();
                int steps = 0;
                while (RtxOptionFactory.progress(setting, value) != Math.max(0, direction)) {
                    Object next = RtxOptionFactory.step(setting, value, direction);
                    assertNotEquals(value, next, setting.id() + " is stuck");
                    double number = ((Number) next).doubleValue();
                    assertTrue(setting.inRange(number), setting.id() + " " + number);
                    value = next;
                    assertTrue(++steps < 300, setting.id() + " never ends");
                }
            }
        }
    }

    @Test
    void steppingAndDraggingFindTheDefaultAgain() {
        assertEquals(1.0, step("sky.moonIntensity", 0.9, 1));
        assertEquals(1.0, RtxOptionFactory.valueAtDrag(game.settings.byId("clouds.size"),
                progress("clouds.size", 1.01)));
    }

    @Test
    void choicesWrapFromLowToUltra() {
        assertEquals(2, step("quality.graphicsPreset", 3, 1));
        assertEquals(3, step("quality.graphicsPreset", 0, 1));
        assertEquals(1, step("dlss.quality", 0, 1));
        assertEquals(true, step("clouds.procedural", false, -1));
        assertEquals(false, step("sky.enabled", true, -1));
        assertEquals(PerformanceProfile.ULTRA.ordinal(),
                step("performance.profile", PerformanceProfile.CUSTOM.ordinal(), -1));
        assertEquals(0, step("performance.profile", 0, -1));
    }

    @Test
    void aNameIsNeededForEveryValue() {
        RtxSetting<Integer> setting = RtxSetting.ofInt("t", SettingGroup.SKY, "l", "t", 0, 2, 0, () -> 0, v -> { });
        assertThrows(IllegalArgumentException.class, () -> setting.withValueNames("a", "b"));
    }
}
