/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.logic;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SunGlareTest {
    private static final float FRAME = 1f / 60f;
    private static final SunGlare.OpenSky OPEN = (x, y, z) -> true;
    private static final SunGlare.OpenSky COVERED = (x, y, z) -> false;
    private static final float[] HIGH_SUN = {0f, 0.8f, 0.6f};

    @AfterEach
    void restoreSetting() {
        SunGlare.setPercent(SunGlare.DEFAULT_PERCENT);
    }

    private static float stare(SunGlare glare, float seconds, float[] at, float[] sun,
                               boolean hasSky, float rain, SunGlare.OpenSky sky) {
        float strength = 0f;
        for (int i = 0; i < Math.round(seconds / FRAME); i++) {
            strength = glare.advance(FRAME, at[0], at[1], at[2], sun, hasSky, rain, sky);
        }
        return strength;
    }

    @Test
    void lookIsFullAtTheSunAndExactlyZeroOutsideItsCone() {
        assertEquals(1f, SunGlare.look(1f));
        assertEquals(0f, SunGlare.look((float) Math.cos(Math.toRadians(36))));
        float previous = 1f;
        for (int degrees = 0; degrees <= 40; degrees++) {
            float look = SunGlare.look((float) Math.cos(Math.toRadians(degrees)));
            assertTrue(look <= previous, "falls with the angle at " + degrees);
            previous = look;
        }
    }

    @Test
    void dazzlesQuicklyThenAdaptsAndRecoversSlowly() {
        SunGlare.setPercent(100);
        SunGlare glare = new SunGlare();
        float peak = stare(glare, 0.6f, HIGH_SUN, HIGH_SUN, true, 0f, OPEN);
        assertTrue(peak > 0.8f, "blinding within half a second: " + peak);
        float adapted = stare(glare, 12f, HIGH_SUN, HIGH_SUN, true, 0f, OPEN);
        assertEquals(SunGlare.ADAPTED_SHARE, adapted, 0.02f);

        float[] away = {0f, 0f, -1f};
        float after = stare(glare, 0.25f, away, HIGH_SUN, true, 0f, OPEN);
        assertTrue(after > 0.35f, "still dazzled a quarter of a second later: " + after);
        assertEquals(0f, stare(glare, 12f, away, HIGH_SUN, true, 0f, OPEN), "and gone in the end");
    }

    @Test
    void onlyAnOpenSunInAClearSkyDazzles() {
        assertEquals(0f, stare(new SunGlare(), 2f, HIGH_SUN, HIGH_SUN, true, 0f, COVERED));
        assertEquals(0f, stare(new SunGlare(), 2f, HIGH_SUN, HIGH_SUN, true, 1f, OPEN));
        assertEquals(0f, stare(new SunGlare(), 2f, HIGH_SUN, HIGH_SUN, false, 0f, OPEN));
        SunGlare.setPercent(0);
        assertEquals(0f, stare(new SunGlare(), 2f, HIGH_SUN, HIGH_SUN, true, 0f, OPEN));
    }

    @Test
    void aLowSunIsWeakerAndTheMoonOnlyFaint() {
        assertTrue(SunGlare.brightness(0.1f, 0f) < SunGlare.brightness(0.8f, 0f));
        assertEquals(0f, SunGlare.brightness(-0.1f, 0f));
        SunGlare.setPercent(100);
        float[] sunBelow = {0f, -0.8f, -0.6f};
        float moon = stare(new SunGlare(), 1f, HIGH_SUN, sunBelow, true, 0f, OPEN);
        assertTrue(moon > 0f && moon <= SunGlare.MOON_SHARE, "moon " + moon);
    }

    @Test
    void runningPastTreesNeverFlashes() {
        // Three to thirty flashes a second is what triggers photosensitive
        // seizures; whatever the row of trees, the picture may only breathe.
        SunGlare.setPercent(100);
        for (int hz = 3; hz <= 30; hz += 3) {
            SunGlare glare = new SunGlare();
            float low = 1f;
            float high = 0f;
            for (int i = 0; i < 600; i++) {
                float at = i * FRAME;
                boolean open = (int) (at * hz * 2) % 2 == 0;
                float strength = glare.follow(open ? 1f : 0f, FRAME);
                if (at > 5f) {
                    low = Math.min(low, strength);
                    high = Math.max(high, strength);
                }
            }
            assertTrue(high - low <= 0.12f, hz + " Hz swings " + (high - low));
        }
    }
}
