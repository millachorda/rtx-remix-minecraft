/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NearlyCutoutTest {
    private static byte[] texels(int clear, int partial, int opaque) {
        byte[] rgba = new byte[(clear + partial + opaque) * 4];
        for (int i = 0; i < clear + partial + opaque; i++) {
            rgba[i * 4 + 3] = (byte) (i < clear ? 0 : i < clear + partial ? 253 : 255);
        }
        return rgba;
    }

    @Test
    void aFewStrayTexelsDoNotMakeAFlowerGlass() {
        assertTrue(BlockTextureManager.SpriteEntry.nearlyCutout(texels(3190, 5, 901)));
        assertTrue(BlockTextureManager.SpriteEntry.nearlyCutout(texels(200, 0, 56)));
        assertTrue(BlockTextureManager.SpriteEntry.nearlyCutout(texels(200, 24, 32)));
    }

    @Test
    void stainedGlassIsNotCutOut() {
        assertFalse(BlockTextureManager.SpriteEntry.nearlyCutout(texels(0, 256, 0)));
        assertFalse(BlockTextureManager.SpriteEntry.nearlyCutout(texels(200, 32, 24)));
    }
}
