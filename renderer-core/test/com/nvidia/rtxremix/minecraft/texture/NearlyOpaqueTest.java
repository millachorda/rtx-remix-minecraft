/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NearlyOpaqueTest {
    @Test
    void onlyAlphaJustShortOfOpaqueCounts() {
        assertTrue(NearlyOpaque.test(new int[] {0xFF112233, 0xF9112233}));
        assertFalse(NearlyOpaque.test(new int[] {0xFF112233, 0xFF000000}));
        assertFalse(NearlyOpaque.test(new int[] {0xF9112233, 0x80112233}));
        assertFalse(NearlyOpaque.test(new int[] {0xFF112233, 0x00000000}));
    }
}
