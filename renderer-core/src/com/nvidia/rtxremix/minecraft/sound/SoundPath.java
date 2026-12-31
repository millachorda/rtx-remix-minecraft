/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/** How the way from a source to the listener colours a sound: walls, liquids and distance. */
final class SoundPath {
    /** Something always gets through: around corners, through gaps, along the structure. */
    static final double MIN_GAIN = 0.12;
    static final double MIN_GAIN_HF = 0.01;
    /** High-frequency loss to the air, in nepers per block. */
    static final double AIR_LOSS_HF = 0.012;
    private static final double DETOUR = 1.0;
    /** Past this loss the result sits on its floor, so the rest of the way need not be read. */
    private static final double BURIED = 3.0;

    private final VoxelRay ray = new VoxelRay();
    private double lossLow;
    private double lossHigh;

    /**
     * @param detours also tries a parallel way one block to each side, so that sound bends
     *                around an edge instead of switching off behind it
     */
    SourceParams trace(AcousticWorld world, double lx, double ly, double lz,
            double sx, double sy, double sz, boolean detours) {
        double dx = sx - lx;
        double dy = sy - ly;
        double dz = sz - lz;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double gain = 1.0;
        double gainHf = 1.0;
        if (distance > 1.0e-3) {
            lossLow = 0.0;
            lossHigh = 0.0;
            walk(world, lx, ly, lz, sx, sy, sz, sx, sy, sz, true);
            gain = Math.exp(-lossLow);
            gainHf = Math.exp(-lossHigh);
            double flat = Math.sqrt(dx * dx + dz * dz);
            if (detours && lossLow > 0.0 && lossLow < BURIED && flat > 1.0e-3) {
                for (int side = -1; side <= 1; side += 2) {
                    double ox = -dz / flat * DETOUR * side;
                    double oz = dx / flat * DETOUR * side;
                    lossLow = 0.0;
                    lossHigh = 0.0;
                    walk(world, lx, ly, lz, lx + ox, ly, lz + oz, sx, sy, sz, true);
                    walk(world, lx + ox, ly, lz + oz, sx + ox, sy, sz + oz, sx, sy, sz, false);
                    walk(world, sx + ox, sy, sz + oz, sx, sy, sz, sx, sy, sz, false);
                    gain += Math.exp(-lossLow);
                    gainHf += Math.exp(-lossHigh);
                }
                gain /= 3.0;
                gainHf /= 3.0;
            }
        }
        // The room carries part of what the wall stops, so the send loses less than the direct sound.
        double send = Math.sqrt(gain);
        double sendHf = Math.sqrt(gainHf);
        gainHf *= Math.exp(-AIR_LOSS_HF * distance);

        int listener = AcousticWorld.liquidAt(world, lx, ly, lz);
        int source = AcousticWorld.liquidAt(world, sx, sy, sz);
        double mediumGain = 1.0;
        double mediumHf = 1.0;
        if (listener == AcousticWorld.LAVA || source == AcousticWorld.LAVA) {
            mediumGain = 0.35;
            mediumHf = 0.03;
        } else if (listener != source) {
            mediumGain = 0.5;
            mediumHf = 0.06;
        } else if (listener == AcousticWorld.WATER) {
            mediumGain = 0.9;
            mediumHf = 0.25;
        }
        return new SourceParams(
                Math.max(MIN_GAIN, gain * mediumGain),
                Math.max(MIN_GAIN_HF, gainHf * mediumHf),
                Math.max(MIN_GAIN, send * mediumGain),
                Math.max(MIN_GAIN_HF, sendHf * mediumHf));
    }

    /**
     * Adds the loss from a to b. The source's own cell never counts, since a block's sounds come
     * from its centre, and neither does the cell the listener's head is in.
     */
    private void walk(AcousticWorld world, double ax, double ay, double az,
            double bx, double by, double bz, double sx, double sy, double sz, boolean skipFirst) {
        double dx = bx - ax;
        double dy = by - ay;
        double dz = bz - az;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int sourceX = (int) Math.floor(sx);
        int sourceY = (int) Math.floor(sy);
        int sourceZ = (int) Math.floor(sz);
        ray.start(ax, ay, az, dx / length, dy / length, dz / length, length);
        boolean first = skipFirst;
        while (lossLow < BURIED && ray.next()) {
            if (first) {
                first = false;
                continue;
            }
            if (ray.x == sourceX && ray.y == sourceY && ray.z == sourceZ) {
                continue;
            }
            int cell = world.sample(ray.x, ray.y, ray.z);
            if ((cell & AcousticWorld.SOLID_MASK) == 0) {
                continue;
            }
            double thickness = ray.solidLength(world, cell);
            AcousticMaterial material = AcousticWorld.material(cell);
            lossLow += material.lossLow * thickness;
            lossHigh += material.lossHigh * thickness;
        }
    }
}
