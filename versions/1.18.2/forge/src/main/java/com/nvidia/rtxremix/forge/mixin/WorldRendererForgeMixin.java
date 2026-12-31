/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Adapts Forge-added render-call parameters to canonical capture policy. */
@Mixin(LevelRenderer.class)
abstract class WorldRendererForgeMixin {
    @Redirect(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/particle/ParticleEngine;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;FLnet/minecraft/client/renderer/culling/Frustum;)V",
                    remap = false
            ))
    private void rtxremix$skipVanillaParticleDraw(
            ParticleEngine particles,
            PoseStack matrices,
            MultiBufferSource.BufferSource vertexConsumers,
            LightTexture lightTexture,
            Camera camera,
            float tickDelta,
            Frustum frustum) {
        if (MinecraftRuntime.shouldDrawVanillaParticles()) {
            particles.render(
                    matrices, vertexConsumers, lightTexture, camera, tickDelta, frustum);
        }
    }
}
