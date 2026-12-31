/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PoseReuseTest {
    @Test
    void nearPosesAreFreshAndFarOnesLastLonger() {
        assertEquals(1, PoseReuse.refreshFrames(0.0));
        assertEquals(1, PoseReuse.refreshFrames(32.0 * 32.0));
        assertEquals(2, PoseReuse.refreshFrames(33.0 * 33.0));
        assertEquals(2, PoseReuse.refreshFrames(64.0 * 64.0));
        assertEquals(PoseReuse.FAR_REFRESH_FRAMES, PoseReuse.refreshFrames(65.0 * 65.0));
    }
}
