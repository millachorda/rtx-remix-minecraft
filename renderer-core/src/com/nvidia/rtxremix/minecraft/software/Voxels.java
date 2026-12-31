/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.util.Arrays;

/**
 * The 16-bit voxel the software tracer walks, and the encoder that packs one 16x16x16 section.
 *
 * <p>A block is {@code kind << 13 | material}. Air has material 0 and, in place of the kind, the
 * size class of the largest aligned empty cube around it (1, 2, 4, 8 or 16 blocks), which lets a
 * ray cross open space quickly while every section stays independent of its neighbours.
 */
public final class Voxels {
    public static final int EDGE = 16;
    public static final int VOLUME = EDGE * EDGE * EDGE;
    public static final int MAX_MATERIALS = 1 << 13;
    /** Air whose whole section is empty. */
    public static final short EMPTY_SECTION = (short) (4 << 13);

    /** An opaque full cube. */
    public static final int CUBE = 0;
    /** A full cube whose texture has holes, such as leaves. */
    public static final int CUTOUT = 1;
    public static final int WATER = 2;
    /** A partial block approximated by one box. */
    public static final int BOX = 3;
    /** A partial block made exactly of half-block octants: slabs and stairs. */
    public static final int OCTANTS = 4;
    /** A block that never stops light: plants, torches, glass. */
    public static final int OPEN = 5;

    /**
     * One packed section. {@code voxels} is null when there is no block. {@code light} holds
     * Minecraft's block and sky light as byte pairs, and is null when all of it is open sky and no
     * lamp. {@code lights} holds {@code localIndex << 13 | material} per light source.
     */
    public record Section(short[] voxels, byte[] light, int[] lights) {
        static final Section EMPTY = new Section(null, null, new int[0]);

        /** Whether the section holds no block at all. */
        public boolean isEmpty() {
            return voxels == null;
        }
    }

    private Voxels() {
    }

    public static int index(int x, int y, int z) {
        return x | y << 4 | z << 8;
    }

    /**
     * Packs a section.
     *
     * @param ids material per block at {@link #index}, 0 for air
     * @param minecraftLight light per block, {@code sky | block << 4}
     */
    public static Section encode(int[] ids, byte[] minecraftLight, MaterialTable materials) {
        byte[] light = spreadLight(ids, minecraftLight, materials);
        // empty[level][cell] says whether an aligned cube of 2^level blocks holds only air.
        boolean[][] empty = new boolean[5][];
        empty[0] = new boolean[VOLUME];
        for (int i = 0; i < VOLUME; i++) {
            empty[0][i] = ids[i] == 0;
        }
        for (int level = 1, edge = 8; level <= 4; level++, edge >>= 1) {
            boolean[] cells = new boolean[edge * edge * edge];
            Arrays.fill(cells, true);
            int fine = edge * 2;
            for (int i = 0; i < fine * fine * fine; i++) {
                if (!empty[level - 1][i]) {
                    int x = i % fine / 2;
                    int y = i / fine % fine / 2;
                    int z = i / fine / fine / 2;
                    cells[x + edge * (y + edge * z)] = false;
                }
            }
            empty[level] = cells;
        }
        if (empty[4][0]) {
            return light == null ? Section.EMPTY : new Section(null, light, Section.EMPTY.lights());
        }
        short[] voxels = new short[VOLUME];
        int[] lights = new int[16];
        int lightCount = 0;
        for (int i = 0; i < VOLUME; i++) {
            int x = i & 15;
            int y = i >> 4 & 15;
            int z = i >> 8;
            int id = ids[i];
            if (id != 0) {
                voxels[i] = (short) (materials.kind(id) << 13 | id);
                if (materials.isLight(id) && isExposed(ids, materials, x, y, z)) {
                    if (lightCount == lights.length) {
                        lights = Arrays.copyOf(lights, lightCount * 2);
                    }
                    lights[lightCount++] = i << 13 | id;
                }
                continue;
            }
            int level = 0;
            while (level < 3) {
                int edge = 16 >> level + 1;
                int shift = level + 1;
                if (!empty[level + 1][(x >> shift) + edge * ((y >> shift) + edge * (z >> shift))]) {
                    break;
                }
                level++;
            }
            voxels[i] = (short) (level << 13);
        }
        return new Section(voxels, light, Arrays.copyOf(lights, lightCount));
    }

    /**
     * Scales light to bytes, and gives solid blocks, which Minecraft leaves dark, the brightest light
     * around them, so smoothing between voxels does not darken every wall. Null for open sky alone.
     */
    private static byte[] spreadLight(int[] ids, byte[] light, MaterialTable materials) {
        byte[] out = new byte[VOLUME * 2];
        boolean open = true;
        for (int i = 0; i < VOLUME; i++) {
            int sky = light[i] & 15;
            int block = light[i] >> 4 & 15;
            if (ids[i] != 0 && materials.kind(ids[i]) == CUBE) {
                for (int axis = 0; axis < 12; axis += 4) {
                    int at = i >> axis & 15;
                    int before = at > 0 ? light[i - (1 << axis)] : 0;
                    int after = at < 15 ? light[i + (1 << axis)] : 0;
                    sky = Math.max(sky, Math.max(before & 15, after & 15));
                    block = Math.max(block, Math.max(before >> 4 & 15, after >> 4 & 15));
                }
            }
            open &= sky == 15 && block == 0;
            out[i * 2] = (byte) (block * 17);
            out[i * 2 + 1] = (byte) (sky * 17);
        }
        return open ? null : out;
    }

    /** Whether any side of a block is not covered by an opaque cube; section borders count as open. */
    private static boolean isExposed(int[] ids, MaterialTable materials, int x, int y, int z) {
        for (int side = 0; side < 6; side++) {
            int step = (side & 1) * 2 - 1;
            int nx = x + (side >> 1 == 0 ? step : 0);
            int ny = y + (side >> 1 == 1 ? step : 0);
            int nz = z + (side >> 1 == 2 ? step : 0);
            if (((nx | ny | nz) & ~15) != 0) {
                return true;
            }
            int id = ids[index(nx, ny, nz)];
            if (id == 0 || materials.kind(id) != CUBE) {
                return true;
            }
        }
        return false;
    }
}
