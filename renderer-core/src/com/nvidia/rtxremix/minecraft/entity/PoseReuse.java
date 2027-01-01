/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

/**
 * How long an off-screen entity may keep its last evaluated pose. Such an entity shows only as a
 * shadow or in a reflection, and its position is still taken fresh every frame.
 */
public final class PoseReuse {
    /** Closer than this the limbs can be a large part of a reflection, so every frame is evaluated. */
    static final double FRESH_BLOCKS = 32.0;
    /** Up to this far the pose is evaluated every other frame, which no shadow or reflection shows. */
    static final double ALTERNATE_BLOCKS = 64.0;
    /** Frames a pose lasts beyond {@link #ALTERNATE_BLOCKS}, the longest reuse there is. */
    public static final int FAR_REFRESH_FRAMES = 4;

    private PoseReuse() {}

    /** Frames between two evaluations of a pose at this squared distance; 1 means no reuse. */
    public static int refreshFrames(double distanceSq) {
        if (distanceSq <= FRESH_BLOCKS * FRESH_BLOCKS) return 1;
        return distanceSq <= ALTERNATE_BLOCKS * ALTERNATE_BLOCKS ? 2 : FAR_REFRESH_FRAMES;
    }
}
