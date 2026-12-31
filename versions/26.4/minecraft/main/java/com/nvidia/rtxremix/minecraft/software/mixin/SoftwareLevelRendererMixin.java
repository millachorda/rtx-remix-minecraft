/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software.mixin;

import com.nvidia.rtxremix.minecraft.software.SoftwareHooks;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the software renderer when solid geometry and water have been drawn. */
@Mixin(LevelRenderer.class)
public class SoftwareLevelRendererMixin {
    @Inject(method = "executeSolid", at = @At("HEAD"))
    private void rtxremix$beforeSolid(CallbackInfo ci) {
        SoftwareHooks.beforeSolid();
    }

    @Inject(method = "executeSolid", at = @At("TAIL"))
    private void rtxremix$afterSolid(CallbackInfo ci) {
        SoftwareHooks.afterSolid();
    }

    @Inject(
            method = "executeClassicTransparency",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;ZZ)V",
                    shift = At.Shift.AFTER
            ))
    private void rtxremix$afterWater(CallbackInfo ci) {
        SoftwareHooks.afterWater();
    }
}
