/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlock;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconBlockEntity;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconScreenData;
import com.nvidia.rtxremix.minecraft.block.CopperBeaconScreenHandler;
import com.nvidia.rtxremix.minecraft.particle.rapids.RapidFoamParticles;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegisterEvent;

/** Forge registrations for gameplay behavior owned by the shared layer. */
public final class ForgeContent {
    private static final ResourceLocation BEACON_ID = new ResourceLocation(
            MinecraftPlatform.RESOURCE_NAMESPACE, CopperBeaconBlock.ID);
    private static final MenuType<CopperBeaconScreenHandler> BEACON_MENU =
            IForgeMenuType.create((syncId, inventory, buffer) ->
                    new CopperBeaconScreenHandler(
                            syncId,
                            inventory,
                            new CopperBeaconScreenData(buffer.readBlockPos())));

    private ForgeContent() {
    }

    public static void register(IEventBus modBus) {
        CopperBeaconScreenHandler.installType(BEACON_MENU);
        modBus.addListener(ForgeContent::onRegister);
    }

    private static void onRegister(RegisterEvent event) {
        event.register(
                Registry.BLOCK_REGISTRY, BEACON_ID, () -> CopperBeaconBlock.INSTANCE);
        event.register(Registry.ITEM_REGISTRY, BEACON_ID, () -> new BlockItem(
                CopperBeaconBlock.INSTANCE,
                new Item.Properties().tab(CreativeModeTab.TAB_DECORATIONS)));
        event.register(
                Registry.BLOCK_ENTITY_TYPE_REGISTRY,
                BEACON_ID,
                () -> CopperBeaconBlockEntity.TYPE);
        event.register(Registry.MENU_REGISTRY, BEACON_ID, () -> BEACON_MENU);
        event.register(
                Registry.PARTICLE_TYPE_REGISTRY,
                id("rapid_foam"),
                () -> RapidFoamParticles.RAPID_FOAM);
        event.register(
                Registry.PARTICLE_TYPE_REGISTRY,
                id("rapid_foam_dot"),
                () -> RapidFoamParticles.RAPID_FOAM_DOT);
        event.register(
                Registry.PARTICLE_TYPE_REGISTRY,
                id("rapid_mist"),
                () -> RapidFoamParticles.RAPID_MIST);
    }

    private static ResourceLocation id(String path) {
        return new ResourceLocation(
                MinecraftPlatform.RESOURCE_NAMESPACE, path);
    }
}
