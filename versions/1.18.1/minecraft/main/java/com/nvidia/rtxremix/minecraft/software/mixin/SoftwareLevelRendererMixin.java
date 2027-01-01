/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Matrix4f;
import com.nvidia.rtxremix.minecraft.software.SoftwareHooks;
import com.nvidia.rtxremix.minecraft.software.SoftwareMode;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the software renderer when terrain layers are drawn and which sections changed. */
@Mixin(LevelRenderer.class)
public class SoftwareLevelRendererMixin {
    @Inject(
            method = "renderChunkLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLcom/mojang/math/Matrix4f;)V",
            at = @At("HEAD"))
    private void rtxremix$beforeLayer(
            RenderType layer, PoseStack view, double x, double y, double z, Matrix4f projection, CallbackInfo ci) {
        SoftwareHooks.beforeLayer(layer, view, projection);
    }

    @Inject(
            method = "renderChunkLayer(Lnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;DDDLcom/mojang/math/Matrix4f;)V",
            at = @At("RETURN"))
    private void rtxremix$afterLayer(
            RenderType layer, PoseStack view, double x, double y, double z, Matrix4f projection, CallbackInfo ci) {
        SoftwareHooks.afterLayer(layer);
    }

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void rtxremix$sectionDirty(int x, int y, int z, boolean important, CallbackInfo ci) {
        SoftwareMode.markDirty(x, y, z);
    }
}
