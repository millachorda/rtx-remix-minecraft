/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.visibility.VisibilityGraphBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.LinkedHashSet;
import net.minecraft.client.renderer.LevelRenderer.RenderChunkInfo;
import net.minecraft.client.renderer.LevelRenderer.RenderChunkStorage;
import net.minecraft.client.renderer.LevelRenderer.RenderInfoMap;

/**
 * Builds vanilla's visibility state on the buffers {@link VisibilityGraphBuffers} keeps
 * across walks instead of two fresh collections sized to the whole storage. Vanilla's
 * fields and readers are unchanged; they see a {@code LinkedHashSet} and a
 * {@code RenderInfoMap}, as before.
 */
@Mixin(RenderChunkStorage.class)
public abstract class RenderableChunksMixin {

    @Redirect(
            method = "<init>",
            at = @At(value = "NEW", target = "(I)Lnet/minecraft/client/renderer/LevelRenderer$RenderInfoMap;"))
    private RenderInfoMap rtxremix$reusedInfoList(int chunkCount) {
        return VisibilityGraphBuffers.current().infos;
    }

    @Redirect(
            method = "<init>",
            at = @At(value = "NEW", target = "(I)Ljava/util/LinkedHashSet;"))
    private LinkedHashSet<RenderChunkInfo> rtxremix$reusedChunkSet(int chunkCount) {
        return VisibilityGraphBuffers.current().chunks;
    }
}
