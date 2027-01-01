/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.util.Arrays;

/**
 * For every 8x8x8 cell of the window, the eight light sources that matter most there, so a pixel
 * looks at eight lights however many the world has.
 */
final class LightGrid {
    static final int CELL = 8;
    static final int EDGE = VoxelWindow.EDGE * Voxels.EDGE / CELL;
    static final int PER_CELL = 8;
    static final int MAX_LIGHTS = 4096;
    /** Floats per light: position, reach; colour, intensity. */
    static final int LIGHT_STRIDE = 8;

    /** Light data, and indices plus one (0 is none), eight per cell. */
    record Result(float[] lights, int count, short[] cells) {
    }

    private LightGrid() {
    }

    /**
     * @param lights x, y, z in blocks from the window's corner, reach in blocks, red, green, blue
     *     and intensity, for each light
     */
    static Result build(float[] lights) {
        int count = lights.length / LIGHT_STRIDE;
        if (count > MAX_LIGHTS) {
            lights = nearest(lights, count);
            count = MAX_LIGHTS;
        }
        short[] cells = new short[EDGE * EDGE * EDGE * PER_CELL];
        float[] weights = new float[cells.length];
        for (int light = 0; light < count; light++) {
            int at = light * LIGHT_STRIDE;
            float reach = lights[at + 3];
            int[] lo = new int[3];
            int[] hi = new int[3];
            for (int axis = 0; axis < 3; axis++) {
                lo[axis] = Math.max(0, (int) Math.floor((lights[at + axis] - reach) / CELL));
                hi[axis] = Math.min(EDGE - 1, (int) Math.floor((lights[at + axis] + reach) / CELL));
            }
            for (int z = lo[2]; z <= hi[2]; z++) {
                for (int y = lo[1]; y <= hi[1]; y++) {
                    for (int x = lo[0]; x <= hi[0]; x++) {
                        float dx = gap(lights[at], x);
                        float dy = gap(lights[at + 1], y);
                        float dz = gap(lights[at + 2], z);
                        float distance2 = dx * dx + dy * dy + dz * dz;
                        if (distance2 < reach * reach) {
                            insert(cells, weights, (x + EDGE * (y + EDGE * z)) * PER_CELL,
                                    (short) (light + 1), lights[at + 7] / (1 + distance2));
                        }
                    }
                }
            }
        }
        return new Result(lights, count, cells);
    }

    /** Distance along one axis from a light to a cell, 0 inside it. */
    private static float gap(float position, int cell) {
        return Math.max(0, Math.max(cell * CELL - position, position - (cell + 1) * CELL));
    }

    private static void insert(short[] cells, float[] weights, int base, short light, float weight) {
        for (int i = base; i < base + PER_CELL; i++) {
            if (weight > weights[i]) {
                float oldWeight = weights[i];
                short oldLight = cells[i];
                weights[i] = weight;
                cells[i] = light;
                weight = oldWeight;
                light = oldLight;
            }
        }
    }

    private static float[] nearest(float[] lights, int count) {
        float center = VoxelWindow.EDGE * Voxels.EDGE / 2f;
        long[] keys = new long[count];
        for (int i = 0; i < count; i++) {
            float dx = lights[i * LIGHT_STRIDE] - center;
            float dy = lights[i * LIGHT_STRIDE + 1] - center;
            float dz = lights[i * LIGHT_STRIDE + 2] - center;
            keys[i] = (long) (dx * dx + dy * dy + dz * dz) << 32 | i;
        }
        Arrays.sort(keys);
        float[] kept = new float[MAX_LIGHTS * LIGHT_STRIDE];
        for (int i = 0; i < MAX_LIGHTS; i++) {
            System.arraycopy(lights, (int) keys[i] * LIGHT_STRIDE, kept, i * LIGHT_STRIDE, LIGHT_STRIDE);
        }
        return kept;
    }
}
