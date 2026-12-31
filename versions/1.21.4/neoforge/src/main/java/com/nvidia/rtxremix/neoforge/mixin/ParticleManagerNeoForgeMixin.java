/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies the canonical particle policy to the draw overload NeoForge adds. */
@Mixin(ParticleEngine.class)
abstract class ParticleManagerNeoForgeMixin {
    @Inject(
            method = "render(Lnet/minecraft/client/Camera;"
                    + "FLnet/minecraft/client/renderer/MultiBufferSource$BufferSource;"
                    + "Lnet/minecraft/client/renderer/culling/Frustum;"
                    + "Ljava/util/function/Predicate;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false)
    private void rtxremix$skipVanillaParticleDraw(CallbackInfo ci) {
        if (!MinecraftRuntime.shouldDrawVanillaParticles()) {
            ci.cancel();
        }
    }
}
