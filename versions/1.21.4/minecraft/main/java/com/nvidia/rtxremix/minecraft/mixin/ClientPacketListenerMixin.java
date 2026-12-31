/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.terrain.WorldRendererTerrainAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Since 1.21.2 a chunk load re-flags its 3x3 column neighbourhood with one
 * {@code setSectionRangeDirty} call instead of a {@code setSectionDirtyWithNeighbors} per
 * section, so {@link WorldRendererMixin}'s chunk-load filter never sees it. The column goes
 * through the same rule here. {@code LevelRenderer.setSectionRangeDirty} itself is not hooked
 * because its other callers must keep their full range.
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
        // Vanilla passes (x - 1, minY, z - 1, x + 1, maxY, z + 1) for the loading column (x, z).
        if (!(Minecraft.getInstance().levelRenderer instanceof WorldRendererTerrainAccess access)
                || !access.rtxremix$flagLoadedColumn(
                        minSectionX + 1, minSectionZ + 1, minSectionY, maxSectionY)) {
            original.call(level, minSectionX, minSectionY, minSectionZ, maxSectionX, maxSectionY, maxSectionZ);
        }
    }
}
