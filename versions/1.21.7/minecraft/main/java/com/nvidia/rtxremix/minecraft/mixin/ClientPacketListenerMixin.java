/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.terrain.NeighbourReflagFilter;
import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkStorageSectionAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.ViewArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * In 1.21.7 a chunk load re-flags its 3x3 column neighbourhood with one
 * {@code setSectionRangeDirty} call instead of a per-section
 * {@code setSectionDirtyWithNeighbors}, so {@link LevelRendererExtractionMixin}'s
 * chunk-load filter never sees it. This restores the 1.21.1 behaviour: every
 * section of the loading column goes through {@code flagLoadedSection}, which
 * flags the column itself and only those neighbours that need the new data.
 * {@code LevelRenderer.setSectionRangeDirty} is not hooked because other
 * callers (biome updates, commands) must keep their full range.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @WrapOperation(
            method = "enableChunkLight",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/multiplayer/ClientLevel;setSectionRangeDirty(IIIIII)V"
            ))
    private void rtxremix$filterChunkLoadReflags(
            ClientLevel level,
            int minSectionX, int minSectionY, int minSectionZ,
            int maxSectionX, int maxSectionY, int maxSectionZ,
            Operation<Void> original) {
        ViewArea viewArea = MinecraftRuntime.isRtxEnabled() && NeighbourReflagFilter.ENABLED
                ? Minecraft.getInstance().levelRenderer.viewArea
                : null;
        if (viewArea == null) {
            original.call(level, minSectionX, minSectionY, minSectionZ, maxSectionX, maxSectionY, maxSectionZ);
            return;
        }
        // Vanilla passes (x - 1, minY, z - 1, x + 1, maxY, z + 1) for the loading column (x, z).
        int cx = minSectionX + 1;
        int cz = minSectionZ + 1;
        BuiltChunkStorageSectionAccess access = (BuiltChunkStorageSectionAccess) viewArea;
        for (int sy = minSectionY; sy <= maxSectionY; sy++) {
            access.rtxremix$flagLoadedSection(cx, sy, cz);
        }
    }
}
