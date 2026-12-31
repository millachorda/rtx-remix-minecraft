/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBuildConcurrency;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Caps the section-builder buffer pool, and with it the number of chunk
 * sections that build concurrently. Vanilla sizes it by memory and logical CPU count;
 * {@link SectionBuildConcurrency} decides how many of those to allocate.
 */
@Mixin(ChunkRenderDispatcher.class)
public abstract class BlockBufferBuilderPoolMixin {

    @ModifyExpressionValue(
            // Both constructors: Forge moves the vanilla body into a second one.
            method = "<init>*",
            // Left out of the refmap, which would narrow the selector to one constructor.
            remap = false,
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I", ordinal = 1))
    private int rtxremix$capSectionBuilders(int max) {
        if (RemixSupport.isDisabled()) {
            return max;
        }
        return SectionBuildConcurrency.cap(max);
    }
}
