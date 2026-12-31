/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftMenus;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlockEntity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;

/** NeoForge's loader entrypoint. Rendering behavior lives in shared code. */
@Mod(RtxRemixNeoForge.MOD_ID)
public final class RtxRemixNeoForge {
    public static final String MOD_ID = "rtx_remix_renderer";

    public RtxRemixNeoForge(IEventBus modBus) {
        MinecraftPlatform.install(new NeoForgePlatformServices());
        MinecraftMenus.install((player, beacon) -> player.openMenu(new BeaconMenuProvider(beacon)));
        NeoForgeContent.register(modBus);
        NeoForgeNetworking.register(modBus);
        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            NeoForgeClientBootstrap.install(modBus);
        }
    }

    /** The beacon's menu, telling the client which block it belongs to. */
    private record BeaconMenuProvider(CopperBeaconBlockEntity beacon) implements MenuProvider {
        @Override
        public Component getDisplayName() {
            return beacon.getDisplayName();
        }

        @Override
        public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
            return beacon.createMenu(containerId, inventory, player);
        }

        @Override
        public void writeClientSideData(AbstractContainerMenu menu, RegistryFriendlyByteBuf buffer) {
            buffer.writeBlockPos(beacon.getBlockPos());
        }
    }
}
