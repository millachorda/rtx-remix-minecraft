/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips vanilla's cloud draw while Remix draws the clouds.
 *
 * <p>Both the main pass and the separate cloud pass of improved transparency draw through
 * this method. That pass has already cleared its target, so skipping the draw leaves it
 * empty and the later cloud blit discards every texel.
 */
@Mixin(CloudRenderer.class)
public abstract class CloudRendererMixin {
    @Inject(
            method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void rtxremix$skipVanillaCloudDraw(CloudStatus status, RenderPass renderPass, CallbackInfo ci) {
        if (MinecraftRuntime.isRemixWorldRendering()
                && MinecraftRuntime.renderer()
                        .getCloudRenderer()
                        .shouldSuppressVanillaClouds()) {
            ci.cancel();
        }
    }
}
