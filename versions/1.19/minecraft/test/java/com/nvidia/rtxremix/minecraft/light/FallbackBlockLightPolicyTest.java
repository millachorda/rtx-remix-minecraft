/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.light;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FallbackBlockLightPolicyTest {
    private static final float EPS = 1e-6f;

    @Test
    void aBrightNonCubeBlockGetsTheFallbackLight() {
        assertTrue(FallbackBlockLightPolicy.eligible(15, false, false, false, false));
        assertTrue(FallbackBlockLightPolicy.eligible(
                FallbackBlockLightPolicy.MIN_LIGHT_LEVEL, false, false, false, false));
    }

    @Test
    void dimBlocksReadThroughTheirTextureAlone() {
        assertFalse(FallbackBlockLightPolicy.eligible(
                FallbackBlockLightPolicy.MIN_LIGHT_LEVEL - 1, false, false, false, false));
        assertFalse(FallbackBlockLightPolicy.eligible(0, false, false, false, false));
    }

    @Test
    void fluidsFireFullCubesAndExcludedBlocksGetNoFallbackLight() {
        assertFalse(FallbackBlockLightPolicy.eligible(15, true, false, false, false), "lava");
        assertFalse(FallbackBlockLightPolicy.eligible(15, false, true, false, false), "fire");
        assertFalse(FallbackBlockLightPolicy.eligible(15, false, false, true, false), "glowstone");
        assertFalse(FallbackBlockLightPolicy.eligible(15, false, false, false, true), "owns its light");
    }

    @Test
    void theSphereSitsAtTheShapeCentreAndPokesPastItsNarrowestSide() {
        // A lantern-sized body: 6 px wide, 9 px tall including the cap.
        float[] s = FallbackBlockLightPolicy.sphere(5 / 16.0, 0, 5 / 16.0, 11 / 16.0, 9 / 16.0, 11 / 16.0);
        assertArrayEquals(new float[]{0.5f, 4.5f / 16f, 0.5f, 3 / 16f + 1 / 16f}, s, EPS);
        assertTrue(s[3] > 3 / 16f, "the housing must not enclose the whole sphere");
    }

    @Test
    void theRadiusIsClampedForThinAndFullShapes() {
        float[] full = FallbackBlockLightPolicy.sphere(0, 0, 0, 1, 1, 1);
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.5f, FallbackBlockLightPolicy.MAX_RADIUS}, full, EPS);

        float[] sliver = FallbackBlockLightPolicy.sphere(0, 0, 0.5, 1, 1, 0.5 + 1e-4);
        assertTrue(sliver[3] >= FallbackBlockLightPolicy.MIN_RADIUS);
        assertTrue(sliver[3] <= FallbackBlockLightPolicy.MAX_RADIUS);
    }

    @Test
    void aShapeReachingOutsideTheBlockKeepsTheLightInsideIt() {
        // A fence-like 1.5-block-tall collision shape.
        float[] s = FallbackBlockLightPolicy.sphere(0.375, 0, 0.375, 0.625, 3.0, 0.625);
        assertTrue(s[1] <= 1.0f);
    }

    @Test
    void anEmptyShapeLightsFromTheBlockCentre() {
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.5f, FallbackBlockLightPolicy.DEFAULT_RADIUS},
                FallbackBlockLightPolicy.sphere(0, 0, 0, 0, 0, 0), EPS);
    }
}
