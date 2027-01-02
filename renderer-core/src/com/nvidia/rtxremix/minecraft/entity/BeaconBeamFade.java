/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

/**
 * Cuts the open end of a beacon beam into ever thinner pieces, so that it dissolves into the sky.
 *
 * <p>Vanilla's last section is 2048 blocks high and shows through its translucent clouds. Path traced clouds hide
 * it: the beam ended below them as if sawn off. Here it thins out to nothing at the height of the clouds.
 */
public final class BeaconBeamFade {
    /** Sections end at a tinting block; only the last one is this high or higher. */
    static final int OPEN_HEIGHT = 1024;
    /** The height at which vanilla's clouds begin. */
    static final int CLOUDS_Y = 192;
    /** Blocks a beam keeps at full width above its beacon, and the least height it thins out over. */
    static final int FULL = 16;
    static final int MIN_FADE = 64;
    static final int STEPS = 24;

    /** Draws one piece: where it starts and how long it is, in blocks, and its width as a share of the whole. */
    public interface Part {
        void draw(int start, int height, float width);
    }

    private BeaconBeamFade() {
    }

    public static void split(int beaconY, int start, int height, Part part) {
        if (height < OPEN_HEIGHT) {
            part.draw(start, height, 1.0f);
            return;
        }
        int full = start + FULL;
        int end = Math.max(full + MIN_FADE, CLOUDS_Y + 8 - beaconY);
        part.draw(start, FULL, 1.0f);
        int from = full;
        for (int step = 1; step <= STEPS; step++) {
            int to = full + (end - full) * step / STEPS;
            if (to > from) {
                float left = 1.0f - (step - 0.5f) / STEPS;
                part.draw(from, to - from, left * (2.0f - left));
            }
            from = to;
        }
    }
}
