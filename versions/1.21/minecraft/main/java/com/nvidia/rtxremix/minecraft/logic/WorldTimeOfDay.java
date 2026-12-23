/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.logic;

import com.nvidia.rtxremix.minecraft.mixin.ClientClockInstanceAccessor;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.level.Level;

/**
 * The world's time of day, read and set the way {@code getDayTime}/{@code setDayTime} did.
 *
 * <p>Minecraft 26.3 replaced the level's day time with world clocks. The old day time was
 * one value every dimension shared; its counterpart is the {@code minecraft:overworld}
 * clock, whose total ticks drive the overworld day timeline. The client mirrors the
 * server's clocks from time packets, so a client-side set lasts until the next one, as a
 * client-side {@code setDayTime} did; setting the integrated server's clock as well keeps
 * the two in step.
 */
public final class WorldTimeOfDay {

    private WorldTimeOfDay() {}

    /** The overworld clock's total ticks: the old {@code Level.getDayTime()}. */
    public static long get(Level level) {
        return level.getOverworldClockTime();
    }

    /**
     * Sets the overworld clock on the client and, when there is one, on the integrated
     * server. The server broadcasts a clock change to every player, so it is only written
     * when it differs.
     */
    public static void set(Minecraft client, long ticks) {
        ClientLevel level = client.level;
        if (level != null) {
            Optional<Holder.Reference<WorldClock>> clock = level.registryAccess().get(WorldClocks.OVERWORLD);
            if (clock.isPresent()) {
                ClientClockInstanceAccessor instance =
                        (ClientClockInstanceAccessor) level.clockManager().getInstance(clock.get());
                instance.rtxremix$setTotalTicks(ticks);
                instance.rtxremix$setPartialTick(0.0F);
                // Attributes evaluated this tick were sampled at the old time.
                level.environmentAttributes().invalidateTickCache();
            }
        }

        MinecraftServer server = client.getSingleplayerServer();
        if (server != null) {
            server.execute(() -> {
                Optional<Holder.Reference<WorldClock>> clock = server.registryAccess().get(WorldClocks.OVERWORLD);
                if (clock.isEmpty()) {
                    return;
                }
                ServerClockManager clocks = server.clockManager();
                if (clocks.getInstance(clock.get()).totalTicks() != ticks) {
                    clocks.setTotalTicks(clock.get(), ticks);
                }
            });
        }
    }
}
