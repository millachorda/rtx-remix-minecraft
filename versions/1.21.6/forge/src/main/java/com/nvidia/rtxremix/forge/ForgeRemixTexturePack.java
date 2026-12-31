/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.KnownPack;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.fml.ModList;

/**
 * The built-in pack of textures that replace vanilla ones only for RTX Remix: the sun,
 * the moon and the explosion particles. It is offered only while {@link RemixSupport}
 * has not disabled Remix, so a session that runs as vanilla sees vanilla's textures.
 * The mod's own resources, LabPBR sidecars included, stay in the mod's resource pack.
 */
final class ForgeRemixTexturePack {
    private static final String PATH = "resourcepacks/remix_textures";
    static final String ID = "mod/" + RtxRemixForge.MOD_ID + ":" + PATH;

    private static boolean reloadRequested;

    private ForgeRemixTexturePack() {
    }

    static void onAddPackFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) {
            return;
        }
        var mod = ModList.get().getModContainerById(RtxRemixForge.MOD_ID)
                .orElseThrow().getModInfo();
        Pack pack = Pack.readMetaAndCreate(
                new PackLocationInfo(
                        ID,
                        Component.literal("RTX Remix textures"),
                        PackSource.BUILT_IN,
                        Optional.of(new KnownPack("forge", ID, mod.getVersion().toString()))),
                new PathPackResources.PathResourcesSupplier(
                        mod.getOwningFile().getFile().findResource(PATH)),
                PackType.CLIENT_RESOURCES,
                new PackSelectionConfig(true, Pack.Position.TOP, false));
        if (pack == null) {
            return;
        }
        // Asked on every repository reload: Remix can be disabled after the first one.
        event.addRepositorySource(packs -> {
            if (!RemixSupport.isDisabled()) {
                packs.accept(pack);
            }
        });
    }

    /**
     * Reloads resources once when Remix was disabled after the pack was already loaded,
     * as when the runtime fails to start, so the rest of the session shows vanilla's.
     */
    static void dropIfRemixDisabled(Minecraft client) {
        if (reloadRequested || !RemixSupport.isDisabled()
                || !client.getResourcePackRepository().getSelectedIds().contains(ID)) {
            return;
        }
        reloadRequested = true;
        client.reloadResourcePacks();
    }
}
