/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BeaconBeamFadeTest {
    @Test
    void aSectionBelowATintingBlockStaysWhole() {
        int[] pieces = {0};
        BeaconBeamFade.split(70, 3, 12, (start, height, width) -> {
            pieces[0]++;
            assertEquals(3, start);
            assertEquals(12, height);
            assertEquals(1.0f, width);
        });
        assertEquals(1, pieces[0]);
    }

    @Test
    void theOpenEndThinsOutWithoutGaps() {
        for (int beaconY : new int[] {-60, 70, 180, 300}) {
            int[] next = {5};
            float[] last = {1.0f};
            BeaconBeamFade.split(beaconY, 5, 2048, (start, height, width) -> {
                assertEquals(next[0], start);
                assertTrue(height > 0 && width <= last[0] && width > 0.0f);
                next[0] = start + height;
                last[0] = width;
            });
            assertTrue(last[0] < 0.1f);
            assertTrue(next[0] >= 5 + BeaconBeamFade.FULL + BeaconBeamFade.MIN_FADE);
        }
    }
}
