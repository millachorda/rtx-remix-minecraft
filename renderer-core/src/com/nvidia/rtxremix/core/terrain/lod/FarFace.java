/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

/**
 * Face directions of far-terrain LOD quads, also used to name the four
 * neighbouring chunk columns of a {@link FarSurfaceInput}.
 *
 * <p>Axes follow Minecraft: north is {@code -Z}, south {@code +Z}, west
 * {@code -X}, east {@code +X}, up {@code +Y}. The values are small dense
 * integers so callers can index tables with them and the output buffer can
 * store them in a byte per quad.</p>
 */
public final class FarFace {
    public static final int UP = 0;
    public static final int NORTH = 1;
    public static final int SOUTH = 2;
    public static final int WEST = 3;
    public static final int EAST = 4;

    public static final int COUNT = 5;

    private static final int[] NORMAL_X = {0, 0, 0, -1, 1};
    private static final int[] NORMAL_Y = {1, 0, 0, 0, 0};
    private static final int[] NORMAL_Z = {0, -1, 1, 0, 0};

    private FarFace() {
    }

    public static int normalX(int face) {
        return NORMAL_X[face];
    }

    public static int normalY(int face) {
        return NORMAL_Y[face];
    }

    public static int normalZ(int face) {
        return NORMAL_Z[face];
    }

    /** True for the four horizontal directions that name a neighbouring column. */
    public static boolean isSide(int face) {
        return face >= NORTH && face <= EAST;
    }
}
