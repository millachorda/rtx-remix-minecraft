/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The lava and sun glare layers follow the camera's surroundings frame by frame. */
class CameraEffectLayersTest {

    private static final class Strengths implements ConfLayerDriver.ConfigLayerApi {
        private final Map<Long, String> paths = new HashMap<>();
        private final Map<String, Float> byFile = new HashMap<>();

        @Override
        public long acquireConfigLayer(String path, float priority, float blendThreshold) {
            long handle = paths.size() + 1L;
            paths.put(handle, Path.of(path).getFileName().toString());
            return handle;
        }

        @Override
        public void setConfigLayerBlending(long handle, float strength, float blendThreshold) {
            byFile.put(paths.get(handle), strength);
        }

        @Override
        public void releaseConfigLayer(long handle) {
        }

        float of(String file) {
            return byFile.getOrDefault(file, 0f);
        }
    }

    private static final ConfLayerDriver.FrameContext NOWHERE = new ConfLayerDriver.FrameContext() {
        @Override public boolean underwater() { return false; }
        @Override public float viewDistanceStrength() { return 0f; }
        @Override public boolean overworld() { return false; }
        @Override public long timeOfDay() { return 0L; }
        @Override public String biomePath() { return null; }
        @Override public double cameraX() { return 0; }
        @Override public double cameraY() { return 0; }
        @Override public double cameraZ() { return 0; }
        @Override public float rainGradient() { return 0f; }
        @Override public float thunderGradient() { return 0f; }
    };

    @Test
    void lavaSwitchesAtOnceAndItsClearerLookOnlyInsideIt(@TempDir Path game) {
        Strengths strengths = new Strengths();
        ConfLayerDriver driver = new ConfLayerDriver();
        driver.acquireAll(strengths, game);
        ZoneRegistry zones = new ZoneRegistry();

        driver.setCameraEffects(false, true, 0f);
        driver.update(NOWHERE, zones);
        assertEquals(0f, strengths.of("lava.conf"));
        assertEquals(0f, strengths.of("lava_clear.conf"), "creative alone changes nothing");

        driver.setCameraEffects(true, false, 0f);
        driver.update(NOWHERE, zones);
        assertEquals(1f, strengths.of("lava.conf"));
        assertEquals(0f, strengths.of("lava_clear.conf"));

        driver.setCameraEffects(true, true, 0f);
        driver.update(NOWHERE, zones);
        assertEquals(1f, strengths.of("lava.conf"));
        assertEquals(1f, strengths.of("lava_clear.conf"));

        driver.setCameraEffects(false, false, 0f);
        driver.update(NOWHERE, zones);
        assertEquals(0f, strengths.of("lava.conf"));
        assertEquals(0f, strengths.of("lava_clear.conf"));
        assertEquals(0f, strengths.of("water.conf"));
    }

    @Test
    void sunGlareIsSentAsGiven(@TempDir Path game) {
        Strengths strengths = new Strengths();
        ConfLayerDriver driver = new ConfLayerDriver();
        driver.acquireAll(strengths, game);
        driver.setCameraEffects(false, false, 0.37f);
        driver.update(NOWHERE, new ZoneRegistry());
        assertEquals(0.37f, strengths.of("sun_glare.conf"));
    }
}
