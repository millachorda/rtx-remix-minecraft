/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/**
 * Estimates the space around the listener from rays spread evenly over the sphere, a few per
 * tick. Each ray remembers its last result, so the estimate follows the listener continuously.
 */
final class RoomProbe {
    private static final double SPEED_OF_SOUND = 343.0;
    /** High-frequency loss to the air between reflections, in nepers per block. */
    private static final double AIR_LOSS_HF = 0.008;
    /** A ray that met nothing but a sliver of a fence or a torch goes on. */
    private static final double MIN_THICKNESS = 0.02;

    private final int rays;
    private final double reach;
    private final int stride;
    /** Distance to the first surface, or a negative value for a ray that escaped. */
    private final double[] distance;
    private final AcousticMaterial[] surface;
    private final VoxelRay ray = new VoxelRay();
    private int cursor;
    private int traced;

    double meanDistance;
    /** Share of the rays that escaped, to the sky or past the reach. */
    double openness;
    double absorption;
    private double absorptionHigh;

    RoomProbe(int rays, double reach) {
        this.rays = rays;
        this.reach = reach;
        this.distance = new double[rays];
        this.surface = new AcousticMaterial[rays];
        // Coprime with the ray count, and close to its golden section: consecutive rays point far apart.
        int step = (int) Math.round(rays * 0.618);
        while (gcd(step, rays) != 1) {
            step++;
        }
        this.stride = step;
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    /** Traces the next {@code count} rays and refreshes the estimate. */
    void advance(AcousticWorld world, double x, double y, double z, int count) {
        int liquid = AcousticWorld.liquidAt(world, x, y, z);
        count = Math.min(count, rays);
        for (int i = 0; i < count; i++) {
            trace(world, cursor, x, y, z, liquid);
            cursor = (cursor + stride) % rays;
        }
        traced = Math.min(rays, traced + count);
        summarize();
    }

    /** True once every direction has been looked at. */
    boolean ready() {
        return traced == rays;
    }

    private void trace(AcousticWorld world, int index, double x, double y, double z, int liquid) {
        double dy = 1.0 - (2.0 * index + 1.0) / rays;
        double ring = Math.sqrt(1.0 - dy * dy);
        double angle = index * Math.PI * (3.0 - Math.sqrt(5.0));
        ray.start(x, y, z, Math.cos(angle) * ring, dy, Math.sin(angle) * ring, reach);
        distance[index] = -1.0;
        surface[index] = null;
        boolean first = true;
        while (ray.next()) {
            if (first) {
                first = false;
                continue;
            }
            int cell = world.sample(ray.x, ray.y, ray.z);
            boolean solid = ray.solidLength(world, cell) > MIN_THICKNESS;
            if (solid || (cell & AcousticWorld.LIQUID_MASK) != liquid) {
                distance[index] = ray.enter;
                surface[index] = solid ? AcousticWorld.material(cell) : AcousticMaterial.LIQUID;
                return;
            }
        }
    }

    private void summarize() {
        double sum = 0.0;
        double low = 0.0;
        double high = 0.0;
        int hits = 0;
        for (int i = 0; i < rays; i++) {
            if (surface[i] != null) {
                sum += distance[i];
                low += surface[i].absorbLow;
                high += surface[i].absorbHigh;
                hits++;
            }
        }
        meanDistance = hits == 0 ? reach : Math.max(0.5, sum / hits);
        openness = 1.0 - (double) hits / rays;
        // An opening absorbs everything that reaches it.
        absorption = (low + rays - hits) / rays;
        absorptionHigh = (high + rays - hits) / rays;
    }

    /**
     * Eyring's reverberation time, with the mean ray length standing for the mean free path 4V/S.
     *
     * @param liquid what the listener's head is in
     */
    ReverbParams reverb(int liquid) {
        double scale = 0.161 * meanDistance;
        double decay = scale / (-4.0 * Math.log(1.0 - Math.min(0.99, absorption)));
        double decayHigh = scale / (-4.0 * Math.log(1.0 - Math.min(0.99, absorptionHigh))
                + 4.0 * AIR_LOSS_HF * meanDistance);
        double enclosed = 1.0 - openness;
        double level = enclosed * enclosed * enclosed * decay / (decay + 0.6);
        double delay = meanDistance / SPEED_OF_SOUND;
        return new ReverbParams(level, liquid == 0 ? 0.89 : 0.2,
                clamp(decay, 0.1, 8.0), clamp(decayHigh / decay, 0.1, 1.0),
                Math.min(0.3, delay), Math.min(0.1, delay));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
