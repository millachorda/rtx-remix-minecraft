/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/** Walks the block cells along a segment, in order, without allocating per step. */
final class VoxelRay {
    int x;
    int y;
    int z;
    /** Distances along the segment at which it enters and leaves the current cell. */
    double enter;
    double exit;

    private double ox;
    private double oy;
    private double oz;
    private double dx;
    private double dy;
    private double dz;
    private double length;
    private double nextX;
    private double nextY;
    private double nextZ;

    /** The direction must be a unit vector. The first {@link #next} yields the starting cell. */
    void start(double ox, double oy, double oz, double dx, double dy, double dz, double length) {
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        this.dx = dx;
        this.dy = dy;
        this.dz = dz;
        this.length = length;
        x = (int) Math.floor(ox);
        y = (int) Math.floor(oy);
        z = (int) Math.floor(oz);
        nextX = boundary(ox, x, dx);
        nextY = boundary(oy, y, dy);
        nextZ = boundary(oz, z, dz);
        exit = -1.0;
    }

    private static double boundary(double origin, int cell, double direction) {
        if (direction == 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        return ((direction > 0.0 ? cell + 1 : cell) - origin) / direction;
    }

    boolean next() {
        if (exit < 0.0) {
            enter = 0.0;
        } else {
            if (exit >= length) {
                return false;
            }
            enter = exit;
            if (nextX <= nextY && nextX <= nextZ) {
                x += dx > 0.0 ? 1 : -1;
                nextX += Math.abs(1.0 / dx);
            } else if (nextY <= nextZ) {
                y += dy > 0.0 ? 1 : -1;
                nextY += Math.abs(1.0 / dy);
            } else {
                z += dz > 0.0 ? 1 : -1;
                nextZ += Math.abs(1.0 / dz);
            }
        }
        exit = Math.min(length, Math.min(nextX, Math.min(nextY, nextZ)));
        return true;
    }

    /** Blocks of material the segment meets in the current cell, given that cell's sample. */
    double solidLength(AcousticWorld world, int cell) {
        if ((cell & AcousticWorld.FULL) != 0) {
            return exit - enter;
        }
        if ((cell & AcousticWorld.PARTIAL) == 0) {
            return 0.0;
        }
        return world.partialLength(x, y, z,
                ox + dx * enter, oy + dy * enter, oz + dz * enter,
                ox + dx * exit, oy + dy * exit, oz + dz * exit);
    }
}
