/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.RepositorySource;

/**
 * The built-in pack of textures that replace vanilla ones only for RTX Remix: the sun,
 * the moon and the explosion particles. It is offered only while {@link RemixSupport}
 * has not disabled Remix, so a session that runs as vanilla sees vanilla's textures.
 * The mod's own resources, LabPBR sidecars included, stay in the mod's resource pack.
 */
public final class RemixTexturePack {
    /** The pack's folder in the mod file. */
    public static final String PATH = "resourcepacks/remix_textures";
    private static final String ID = "mod/rtx_remix_renderer:" + PATH;

    private static boolean reloadRequested;

    private RemixTexturePack() {
    }

    /** Offers the pack at {@code root} to the loader's client pack repository, below user packs. */
    public static void addTo(Consumer<RepositorySource> repository, Path root) {
        Pack pack = Pack.readMetaAndCreate(
                new PackLocationInfo(
                        ID,
                        Component.literal("RTX Remix textures"),
                        PackSource.BUILT_IN,
                        Optional.empty()),
                new PathPackResources.PathResourcesSupplier(root),
                PackType.CLIENT_RESOURCES,
                new PackSelectionConfig(true, Pack.Position.BOTTOM, false));
        if (pack == null) {
            return;
        }
        // Asked on every repository reload: Remix can be disabled after the first one.
        repository.accept(packs -> {
            if (!RemixSupport.isDisabled()) {
                packs.accept(pack);
            }
        });
    }

    /**
     * Reloads resources once when Remix was disabled after the pack was already loaded,
     * as when the runtime fails to start, so the rest of the session shows vanilla's.
     */
    public static void dropIfRemixDisabled(Minecraft client) {
        if (reloadRequested || !RemixSupport.isDisabled()
                || !client.getResourcePackRepository().getSelectedIds().contains(ID)) {
            return;
        }
        reloadRequested = true;
        client.reloadResourcePacks();
    }
}
