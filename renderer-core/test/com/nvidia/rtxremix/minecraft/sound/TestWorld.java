/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/** A world given by a function of the cell; its partial cells are slabs, solid in their lower half. */
final class TestWorld implements AcousticWorld {
    interface Cells {
        int at(int x, int y, int z);
    }

    static final int STONE = AcousticWorld.solid(AcousticMaterial.STONE, true);
    static final int WOOD = AcousticWorld.solid(AcousticMaterial.WOOD, true);
    static final int WOOL = AcousticWorld.solid(AcousticMaterial.WOOL, true);
    static final int GRASS = AcousticWorld.solid(AcousticMaterial.EARTH, true);

    Cells cells;
    int samples;

    TestWorld(Cells cells) {
        this.cells = cells;
    }

    /** A closed room of the given material whose inside spans the given half sizes around 0. */
    static TestWorld room(int halfWidth, int halfHeight, int material) {
        return new TestWorld((x, y, z) -> Math.abs(x) > halfWidth || Math.abs(y) > halfHeight
                || Math.abs(z) > halfWidth ? material : 0);
    }

    static TestWorld field() {
        return new TestWorld((x, y, z) -> y < -1 ? GRASS : 0);
    }

    /** A wall of the given thickness starting at x = 3. */
    static TestWorld wall(int material, int thickness) {
        return new TestWorld((x, y, z) -> x >= 3 && x < 3 + thickness ? material : 0);
    }

    @Override
    public int sample(int x, int y, int z) {
        samples++;
        return cells.at(x, y, z);
    }

    @Override
    public double partialLength(int x, int y, int z,
            double ax, double ay, double az, double bx, double by, double bz) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;
        return (ay + by) / 2.0 - y < 0.5 ? Math.sqrt(dx * dx + dy * dy + dz * dz) : 0.0;
    }
}
