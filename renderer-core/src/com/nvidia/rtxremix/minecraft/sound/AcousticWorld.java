/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/**
 * The blocks around the listener as the acoustics see them. Read on the client thread only.
 * A cell is packed in an int so that a ray costs no allocation; 0 is open air.
 */
public interface AcousticWorld {
    int EMPTY = 0;
    int WATER = 1;
    int LAVA = 2;
    int LIQUID_MASK = 3;
    /** The block fills part of its cell; {@link #partialLength} says how much of a ray it meets. */
    int PARTIAL = 4;
    int FULL = 8;
    int SOLID_MASK = PARTIAL | FULL;
    int MATERIAL_SHIFT = 4;
    AcousticMaterial[] MATERIALS = AcousticMaterial.values();

    int sample(int x, int y, int z);

    /** Blocks of material the segment from a to b, inside the given PARTIAL cell, crosses. */
    double partialLength(int x, int y, int z,
            double ax, double ay, double az, double bx, double by, double bz);

    static int solid(AcousticMaterial material, boolean full) {
        return material.ordinal() << MATERIAL_SHIFT | (full ? FULL : PARTIAL);
    }

    static AcousticMaterial material(int cell) {
        return MATERIALS[cell >> MATERIAL_SHIFT];
    }

    /** The liquid at a point: 0, {@link #WATER} or {@link #LAVA}. */
    static int liquidAt(AcousticWorld world, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        int liquid = world.sample(bx, by, bz) & LIQUID_MASK;
        // A liquid with nothing on top stops 8/9 of the way up its cell.
        if (liquid != 0 && y - by > 8.0 / 9.0
                && (world.sample(bx, by + 1, bz) & LIQUID_MASK) != liquid) {
            return 0;
        }
        return liquid;
    }
}
