/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software.mixin;

import com.mojang.blaze3d.textures.GpuSampler;
import com.nvidia.rtxremix.minecraft.software.SoftwareHooks;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the software renderer when solid terrain, and later water, is drawn. */
@Mixin(ChunkSectionsToRender.class)
public class SoftwareChunkSectionsMixin {
    @Inject(
            method = "renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V",
            at = @At("HEAD"))
    private void rtxremix$beforeGroup(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
        SoftwareHooks.beforeGroup(group);
    }

    @Inject(
            method = "renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/blaze3d/textures/GpuSampler;)V",
            at = @At("RETURN"))
    private void rtxremix$afterGroup(ChunkSectionLayerGroup group, GpuSampler sampler, CallbackInfo ci) {
        SoftwareHooks.afterGroup(group);
    }
}
