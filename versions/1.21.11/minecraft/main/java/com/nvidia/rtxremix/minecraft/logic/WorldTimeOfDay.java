/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.logic;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * The world's time of day, one value every dimension shares.
 *
 * <p>The client mirrors the server's from time packets, so a client-side set lasts until
 * the next one; setting the integrated server's as well keeps the two in step.
 */
public final class WorldTimeOfDay {

    private WorldTimeOfDay() {}

    public static long get(Level level) {
        return level.getDayTime();
    }

    /** Sets the day time on the client and, when there is one, on the integrated server. */
    public static void set(Minecraft client, long ticks) {
        ClientLevel level = client.level;
        if (level != null) {
            level.getLevelData().setDayTime(ticks);
            // Attributes evaluated this tick were sampled at the old time.
            level.environmentAttributes().invalidateTickCache();
        }

        MinecraftServer server = client.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> {
                // The other dimensions' level data derives from the overworld's.
                ServerLevel overworld = server.overworld();
                if (overworld.getDayTime() != ticks) {
                    overworld.setDayTime(ticks);
                }
            });
        }
    }
}
