/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import com.nvidia.rtxremix.minecraft.MinecraftNetworking;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlock;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlockEntity;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconScreenData;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconScreenHandler;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconUpdatePayload;
import com.nvidia.rtxremix.minecraft.particle.rapids.RapidFoamParticles;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.screenhandler.v1.ExtendedScreenHandlerType;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.inventory.MenuType;

/** Fabric registrations for shared Minecraft content and its control packet. */
public final class FabricContent {
    private FabricContent() {
    }

    public static void register() {
        ResourceLocation beaconId =
                new ResourceLocation(
                        MinecraftPlatform.RESOURCE_NAMESPACE, CopperBeaconBlock.ID);
        Registry.register(Registry.BLOCK, beaconId, CopperBeaconBlock.INSTANCE);
        Registry.register(
                Registry.ITEM,
                beaconId,
                new BlockItem(CopperBeaconBlock.INSTANCE, new Item.Properties().tab(CreativeModeTab.TAB_DECORATIONS)));
        Registry.register(
                Registry.BLOCK_ENTITY_TYPE, beaconId, CopperBeaconBlockEntity.TYPE);

        MenuType<CopperBeaconScreenHandler> menuType = new ExtendedScreenHandlerType<>(
                (syncId, inventory, buffer) -> new CopperBeaconScreenHandler(
                        syncId, inventory, CopperBeaconScreenData.read(buffer)));
        CopperBeaconScreenHandler.installType(menuType);
        Registry.register(Registry.MENU, beaconId, menuType);
        Registry.register(
                Registry.PARTICLE_TYPE,
                id("rapid_foam"),
                RapidFoamParticles.RAPID_FOAM);
        Registry.register(
                Registry.PARTICLE_TYPE,
                id("rapid_foam_dot"),
                RapidFoamParticles.RAPID_FOAM_DOT);
        Registry.register(
                Registry.PARTICLE_TYPE,
                id("rapid_mist"),
                RapidFoamParticles.RAPID_MIST);

        ServerPlayNetworking.registerGlobalReceiver(
                CopperBeaconUpdatePayload.ID,
                (server, player, handler, buffer, responseSender) -> {
                    CopperBeaconUpdatePayload payload = CopperBeaconUpdatePayload.read(buffer);
                    server.execute(() ->
                            MinecraftNetworking.handleServerPayload(player, payload));
                });
    }

    private static ResourceLocation id(String path) {
        return new ResourceLocation(
                MinecraftPlatform.RESOURCE_NAMESPACE, path);
    }
}
