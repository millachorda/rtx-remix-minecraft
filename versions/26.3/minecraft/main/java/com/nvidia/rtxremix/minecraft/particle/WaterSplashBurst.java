/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.particle;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.material.FluidState;

/**
 * Extra splash when the local player enters water. Vanilla's own splash is about
 * a dozen tiny drops, and on a fast entry it spawns them under the surface, where
 * {@code WaterDropParticle} removes them on their first tick.
 */
public final class WaterSplashBurst {
    static final boolean ENABLED = Boolean.parseBoolean(
            System.getProperty("rtxremix.waterSplash", "true"));
    static final int MIN_COUNT = 24;
    static final int MAX_COUNT = 160;
    private static final int MAX_SURFACE_SCAN = 4;

    private static boolean wasInWater = true;
    private static double previousDy;

    private WaterSplashBurst() {}

    /** Particle count for an entry at {@code downSpeed} blocks per tick. */
    static int count(double downSpeed) {
        double speed = Math.max(0.0, downSpeed);
        return (int) Math.min(MAX_COUNT, Math.round(MIN_COUNT + speed * 140.0));
    }

    /** Horizontal radius of the burst around the entry point. */
    static double radius(double downSpeed) {
        return Math.min(2.0, 0.5 + Math.max(0.0, downSpeed) * 1.2);
    }

    /** Called once per client tick. */
    public static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (!ENABLED || player == null || level == null) {
            wasInWater = true; // no burst on join or respawn inside water
            return;
        }
        boolean inWater = player.isInWater();
        double dy = player.getDeltaMovement().y;
        if (inWater && !wasInWater) {
            // Water drag has already slowed this tick's motion; the last airborne tick has the impact speed.
            spawn(level, player.getX(), player.getY(), player.getZ(),
                    Math.max(-previousDy, -dy), level.getRandom());
        }
        wasInWater = inWater;
        previousDy = dy;
    }

    private static void spawn(ClientLevel level, double x, double y, double z,
                              double downSpeed, RandomSource random) {
        double surface = surfaceY(level, x, y, z);
        int count = count(downSpeed);
        double radius = radius(downSpeed);
        double spray = 0.08 + Math.min(1.0, Math.max(0.0, downSpeed)) * 0.25;
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double dx = Math.cos(angle);
            double dz = Math.sin(angle);
            double r = radius * Math.sqrt(random.nextDouble());
            double px = x + dx * r;
            double pz = z + dz * r;
            if (i % 3 == 0) {
                // Non-zero ya: SplashParticle keeps its own 0.1-0.3 upward kick, a tall drop.
                level.addParticle(ParticleTypes.SPLASH, px, surface, pz, 0.0, 1.0, 0.0);
            } else {
                // ya == 0: SplashParticle uses xa/za as outward speed with a 0.1 lift.
                double s = spray * (0.5 + random.nextDouble());
                level.addParticle(ParticleTypes.SPLASH, px, surface, pz, dx * s, 0.0, dz * s);
            }
        }
    }

    /** Top of the water column the player is in, so drops never start under the surface. */
    private static double surfaceY(ClientLevel level, double x, double y, double z) {
        BlockPos.MutableBlockPos pos = BlockPos.containing(x, y, z).mutable();
        FluidState fluid = level.getFluidState(pos);
        if (!fluid.is(FluidTags.WATER)) return y + 0.02;
        for (int i = 0; i < MAX_SURFACE_SCAN; i++) {
            FluidState above = level.getFluidState(pos.above());
            if (!above.is(FluidTags.WATER)) break;
            pos.move(0, 1, 0);
            fluid = above;
        }
        return pos.getY() + fluid.getHeight(level, pos) + 0.02;
    }
}
