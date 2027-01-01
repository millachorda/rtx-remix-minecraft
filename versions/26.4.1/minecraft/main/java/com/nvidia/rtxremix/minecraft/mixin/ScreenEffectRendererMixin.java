/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Leaves out vanilla's fire overlay while Remix draws the world: the flames of
 * {@code BurningView} are part of the scene instead. The method is matched by name
 * alone because NeoForge gives it another parameter.
 */
@Mixin(ScreenEffectRenderer.class)
public abstract class ScreenEffectRendererMixin {
    @Inject(method = "submitFire", at = @At("HEAD"), cancellable = true)
    private static void rtxremix$replaceFireOverlay(CallbackInfo ci) {
        if (MinecraftRuntime.isRtxEnabled() && MinecraftRuntime.renderer() != null) {
            ci.cancel();
        }
    }
}
