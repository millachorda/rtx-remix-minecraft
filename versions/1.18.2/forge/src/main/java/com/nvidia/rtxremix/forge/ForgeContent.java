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
import java.util.function.Consumer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.IForgeRegistryEntry;

/** Forge registrations for gameplay behavior owned by the shared layer. */
public final class ForgeContent {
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
        register(modBus, ForgeRegistries.BLOCKS, entries -> entries.register(
                CopperBeaconBlock.ID, () -> CopperBeaconBlock.INSTANCE));
        register(modBus, ForgeRegistries.ITEMS, entries -> entries.register(
                CopperBeaconBlock.ID,
                () -> new BlockItem(
                        CopperBeaconBlock.INSTANCE,
                        new Item.Properties().tab(CreativeModeTab.TAB_DECORATIONS))));
        register(modBus, ForgeRegistries.BLOCK_ENTITIES, entries -> entries.register(
                CopperBeaconBlock.ID, () -> CopperBeaconBlockEntity.TYPE));
        register(modBus, ForgeRegistries.CONTAINERS, entries -> entries.register(
                CopperBeaconBlock.ID, () -> BEACON_MENU));
        register(modBus, ForgeRegistries.PARTICLE_TYPES, entries -> {
            entries.register("rapid_foam", () -> RapidFoamParticles.RAPID_FOAM);
            entries.register("rapid_foam_dot", () -> RapidFoamParticles.RAPID_FOAM_DOT);
            entries.register("rapid_mist", () -> RapidFoamParticles.RAPID_MIST);
        });
    }

    private static <T extends IForgeRegistryEntry<T>> void register(
            IEventBus modBus, IForgeRegistry<T> registry, Consumer<DeferredRegister<T>> entries) {
        DeferredRegister<T> register =
                DeferredRegister.create(registry, MinecraftPlatform.RESOURCE_NAMESPACE);
        entries.accept(register);
        register.register(modBus);
    }
}
