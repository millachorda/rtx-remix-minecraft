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

/** The world's time of day, read from the client and set on it and on the integrated server. */
public final class WorldTimeOfDay {
    private WorldTimeOfDay() {}

    public static long get(Level level) {
        return level.getDayTime();
    }

    /**
     * Sets the day time on the client and, when there is one, on every level of the
     * integrated server, so the server's next time packet does not undo it.
     */
    public static void set(Minecraft client, long ticks) {
        ClientLevel level = client.level;
        if (level != null) {
            level.getLevelData().setDayTime(ticks);
        }
        MinecraftServer server = client.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> {
                for (ServerLevel world : server.getAllLevels()) {
                    world.setDayTime(ticks);
                }
            });
        }
    }
}
