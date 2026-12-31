/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaterSplashBurstTest {
    @Test
    void stepInIsSmallAndRisingOrUpwardMotionNeverGoesBelowMinimum() {
        assertEquals(WaterSplashBurst.MIN_COUNT, WaterSplashBurst.count(0.0));
        assertEquals(WaterSplashBurst.MIN_COUNT, WaterSplashBurst.count(-0.4));
    }

    @Test
    void countGrowsWithDownwardSpeedAndIsCapped() {
        int step = WaterSplashBurst.count(0.08);
        int jump = WaterSplashBurst.count(0.4);
        assertTrue(jump > step, "a jump splashes more than stepping in");
        assertEquals(WaterSplashBurst.MAX_COUNT, WaterSplashBurst.count(3.9));
        assertTrue(WaterSplashBurst.count(1.0E9) <= WaterSplashBurst.MAX_COUNT);
    }

    @Test
    void radiusGrowsWithSpeedAndIsCapped() {
        assertEquals(0.5, WaterSplashBurst.radius(0.0), 1.0E-9);
        assertTrue(WaterSplashBurst.radius(0.5) > WaterSplashBurst.radius(0.1));
        assertEquals(2.0, WaterSplashBurst.radius(50.0), 1.0E-9);
    }
}
