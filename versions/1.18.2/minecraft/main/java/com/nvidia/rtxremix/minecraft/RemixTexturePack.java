/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.RepositorySource;
import java.io.IOException;
import net.minecraft.network.chat.TextComponent;

/**
 * The built-in pack of textures that replace vanilla ones only for RTX Remix: the sun,
 * the moon and the explosion particles. It is offered only while {@link RemixSupport}
 * has not disabled Remix, so a session that runs as vanilla sees vanilla's textures.
 * The mod's own resources, LabPBR sidecars included, stay in the mod's resource pack.
 */
public final class RemixTexturePack {
    /** The pack's folder in the mod file. */
    public static final String PATH = "resourcepacks/remix_textures";
    public static final String ID = "mod/rtx_remix_renderer:" + PATH;

    private static boolean reloadRequested;

    private RemixTexturePack() {
    }

    /** Offers the pack {@code resources} opens to the loader's client pack repository, below user packs. */
    public static void addTo(Consumer<RepositorySource> repository, Supplier<PackResources> resources) {
        // Asked on every repository reload: Remix can be disabled after the first one.
        repository.accept((packs, factory) -> {
            if (RemixSupport.isDisabled()) {
                return;
            }
            PackMetadataSection metadata;
            try (PackResources opened = resources.get()) {
                metadata = opened.getMetadataSection(PackMetadataSection.SERIALIZER);
            } catch (IOException e) {
                MinecraftRuntime.LOGGER.warn("RTX Remix texture pack cannot be read", e);
                return;
            }
            if (metadata != null) {
                packs.accept(factory.create(
                        ID, new TextComponent("RTX Remix textures"), true, resources,
                        metadata, Pack.Position.BOTTOM, PackSource.BUILT_IN));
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
