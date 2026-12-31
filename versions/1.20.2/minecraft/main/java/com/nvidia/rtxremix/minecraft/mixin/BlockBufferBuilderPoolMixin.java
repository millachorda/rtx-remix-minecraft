/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBuildConcurrency;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Caps the section-builder buffer pool, and with it the number of chunk
 * sections that build concurrently. Vanilla passes the logical CPU count;
 * {@link SectionBuildConcurrency} decides how many of those to allocate.
 */
@Mixin(SectionRenderDispatcher.class)
public abstract class BlockBufferBuilderPoolMixin {

    private static final String rtxremix$CONSTRUCTOR =
            "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;"
                    + "Lnet/minecraft/client/renderer/LevelRenderer;"
                    + "Ljava/util/concurrent/Executor;Z"
                    + "Lnet/minecraft/client/renderer/SectionBufferBuilderPack;";

    // The constructor sizes its own pool here; Forge and NeoForge move that body to an
    // overload with a trailing count.
    @ModifyExpressionValue(
            method = {rtxremix$CONSTRUCTOR + ")V", rtxremix$CONSTRUCTOR + "I)V"},
            at = @At(value = "INVOKE", target = "Ljava/lang/Runtime;availableProcessors()I",
                    remap = false))
    private int rtxremix$capSectionBuilders(int max) {
        if (RemixSupport.isDisabled()) {
            return max;
        }
        return SectionBuildConcurrency.cap(max);
    }
}
