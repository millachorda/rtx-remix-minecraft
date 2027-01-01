/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import java.util.Arrays;

/**
 * The surface of one 16x16 chunk column as the extended horizon keeps it: per
 * block column the top-face plane and the top block, the block under it, the
 * bed under a water top, the biome at the top, and the tree canopy above the
 * ground, if any. The top is the ground: canopy blocks (leaves, logs and the
 * like) are skipped and kept as a separate thin layer from its top plane down
 * to {@link #canopyBottom}. States and biomes are ids into the cache's
 * {@link HorizonPalette}s, so a column is a few short arrays and is stored as
 * is in a {@link HorizonTileCodec} tile.
 *
 * <p>Cells are row-major, {@code z * 16 + x}. A height is the Y of the face
 * plane, the block's Y plus one; {@link #NO_SURFACE} marks a block column with
 * nothing to draw (void, or a floor that was not found). A state id of
 * {@link #NO_STATE} marks a block under the top that was not found.
 *
 * <p>{@link #stamp} is the time, in epoch milliseconds, of the source the
 * column was read from; {@link HorizonCachePolicy} compares it with the
 * source's current stamp.
 */
public final class HorizonColumn {
    public static final int SIZE = 16;
    public static final int CELLS = SIZE * SIZE;
    public static final short NO_SURFACE = Short.MIN_VALUE;
    public static final short NO_STATE = -1;

    public final int cx;
    public final int cz;
    public long stamp;
    public final short[] topHeight = new short[CELLS];
    public final short[] topState = new short[CELLS];
    public final short[] floorHeight = new short[CELLS];
    public final short[] floorState = new short[CELLS];
    public final short[] biome = new short[CELLS];
    /** The block under the top block, {@link #NO_STATE} where not found or under water. */
    public final short[] subState = new short[CELLS];
    public final short[] canopyHeight = new short[CELLS];
    public final short[] canopyState = new short[CELLS];
    /** The plane the canopy's skirts stop at, at or above the top. */
    public final short[] canopyBottom = new short[CELLS];

    public HorizonColumn(int cx, int cz) {
        this.cx = cx;
        this.cz = cz;
        Arrays.fill(topHeight, NO_SURFACE);
        Arrays.fill(floorHeight, NO_SURFACE);
        Arrays.fill(subState, NO_STATE);
        Arrays.fill(canopyHeight, NO_SURFACE);
        Arrays.fill(canopyBottom, NO_SURFACE);
    }

    public static int index(int x, int z) {
        return z * SIZE + x;
    }

    /**
     * This column's surface standing at {@code (toCx, toCz)}. Along an axis an odd number of chunks away it is
     * mirrored, so a row of copies meets this column, and each other, at equal heights.
     */
    public HorizonColumn continuedAt(int toCx, int toCz) {
        boolean flipX = (toCx - cx & 1) != 0;
        boolean flipZ = (toCz - cz & 1) != 0;
        HorizonColumn out = new HorizonColumn(toCx, toCz);
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int from = index(flipX ? SIZE - 1 - x : x, flipZ ? SIZE - 1 - z : z);
                int to = index(x, z);
                out.topHeight[to] = topHeight[from];
                out.topState[to] = topState[from];
                out.floorHeight[to] = floorHeight[from];
                out.floorState[to] = floorState[from];
                out.biome[to] = biome[from];
                out.subState[to] = subState[from];
                out.canopyHeight[to] = canopyHeight[from];
                out.canopyState[to] = canopyState[from];
                out.canopyBottom[to] = canopyBottom[from];
            }
        }
        return out;
    }

    /** Whether no block column has a surface. */
    public boolean isEmpty() {
        for (short height : topHeight) {
            if (height != NO_SURFACE) return false;
        }
        return true;
    }

    /** Whether the surface content, everything but the stamp, is the same. */
    public boolean sameSurface(HorizonColumn other) {
        return other != null
                && Arrays.equals(topHeight, other.topHeight)
                && Arrays.equals(topState, other.topState)
                && Arrays.equals(floorHeight, other.floorHeight)
                && Arrays.equals(floorState, other.floorState)
                && Arrays.equals(biome, other.biome)
                && Arrays.equals(subState, other.subState)
                && Arrays.equals(canopyHeight, other.canopyHeight)
                && Arrays.equals(canopyState, other.canopyState)
                && Arrays.equals(canopyBottom, other.canopyBottom);
    }

    /** Top heights as ints, {@code noSurface} where a cell has none. */
    public int[] topHeightsAsInts(int noSurface) {
        int[] out = new int[CELLS];
        for (int i = 0; i < CELLS; i++) {
            out[i] = topHeight[i] == NO_SURFACE ? noSurface : topHeight[i];
        }
        return out;
    }

    /** Clamps a world Y to the stored range; {@link #NO_SURFACE} is never produced. */
    public static short clampHeight(int y) {
        return (short) Math.max(Short.MIN_VALUE + 1, Math.min(Short.MAX_VALUE, y));
    }
}
