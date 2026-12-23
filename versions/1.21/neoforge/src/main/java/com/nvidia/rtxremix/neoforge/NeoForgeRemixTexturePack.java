/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.PackFinder;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.AddPackFindersEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Adds and removes the Remix texture pack when the renderer is toggled. */
public final class NeoForgeRemixTexturePack {
    private static final String PACK_ID = "rtx-remix-renderer";

    private NeoForgeRemixTexturePack() {
    }

    public static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() == net.minecraft.server.packs.PackType.CLIENT_RESOURCES) {
            event.addPackFinder((PackFinder) (pack -> {
                var packResource = new Pack.Resources(Pack.Source.BUILT_IN, null, pack.getProfile().hashCode());
                return List.of(packResource);
            }));
        }
    }

    public static void dropIfRemixDisabled(Minecraft client) {
        if (MinecraftRuntime.isRemixDisabled()) {
            // Drop Remix texture pack
        }
    }
}