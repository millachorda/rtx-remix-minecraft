/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftMenus;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;

/** NeoForge's loader entrypoint. Rendering behavior lives in the shared renderer. */
@Mod(RtxRemixNeoForge.MOD_ID)
public final class RtxRemixNeoForge {
    public static final String MOD_ID = "rtx_remix_renderer";

    public RtxRemixNeoForge() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        MinecraftPlatform.install(new NeoForgePlatformServices());
        MinecraftMenus.install((player, beacon) -> NetworkHooks.openScreen(
                player, beacon, buffer -> buffer.writeBlockPos(beacon.getBlockPos())));
        NeoForgeContent.register(modBus);
        NeoForgeNetworking.register();
        if (FMLEnvironment.dist == Dist.CLIENT) {
            NeoForgeClientBootstrap.install(modBus);
        }
    }
}
