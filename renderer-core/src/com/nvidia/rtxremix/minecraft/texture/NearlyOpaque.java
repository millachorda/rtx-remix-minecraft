/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

/**
 * Textures meant to be opaque whose alpha stops just short of 255.
 *
 * <p>Minecraft 26 draws a block as translucent when its texture has any alpha in between, and a path traced
 * translucent block is glass: the amethyst block of RTX Remix Materials, with alpha 249 to 254, came out as
 * white and black blotches.
 */
public final class NearlyOpaque {
    private static final int MIN_ALPHA = 240;

    private NearlyOpaque() {
    }

    /** Whether every pixel is opaque or so close to it that no eye could tell, and at least one is not opaque. */
    public static boolean test(int[] argb) {
        int lowest = 255;
        for (int pixel : argb) {
            lowest = Math.min(lowest, pixel >>> 24);
        }
        return lowest >= MIN_ALPHA && lowest < 255;
    }
}
