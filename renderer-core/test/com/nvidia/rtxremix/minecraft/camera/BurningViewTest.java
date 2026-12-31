/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BurningViewTest {

    @Test
    void theFlamesLoopWithoutAJump() {
        for (int i = 0; i < 100; i++) {
            float u = (i % 10 + 0.5f) / 10f;
            float v = (i / 10 + 0.5f) / 10f;
            assertEquals(BurningView.heat(u, v, 0f), BurningView.heat(u, v, 1f), 1e-4f);
        }
    }

    @Test
    void theyThinOutUpwardsAndLeaveEveryFramesEdgeClear() {
        byte[] sheet = BurningView.sheet();
        int side = BurningView.CELL * BurningView.SIDE;
        long low = 0;
        long high = 0;
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int alpha = sheet[(y * side + x) * 4 + 3] & 255;
                int inCell = y % BurningView.CELL;
                if (inCell == 0 || x % BurningView.CELL == 0) assertTrue(alpha < 8, "edge at " + x + "," + y);
                if (inCell > BurningView.CELL * 3 / 4) low += alpha;
                if (inCell < BurningView.CELL / 4) high += alpha;
            }
        }
        assertTrue(low > 4 * high, low + " below against " + high + " above");
    }
}
