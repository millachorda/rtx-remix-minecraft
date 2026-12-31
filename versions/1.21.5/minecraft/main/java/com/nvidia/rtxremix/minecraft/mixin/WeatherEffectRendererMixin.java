/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands vanilla's rain and snow vertices to the Remix weather pass instead of the GL frame. */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    private static final String rtxremix$RENDER =
            "render(Lnet/minecraft/world/level/Level;Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "IFLnet/minecraft/world/phys/Vec3;)V";

    private RemixWeatherRenderer rtxremix$weatherRenderer;

    @ModifyVariable(method = rtxremix$RENDER, at = @At("HEAD"), argsOnly = true)
    private MultiBufferSource rtxremix$beginWeatherCapture(MultiBufferSource vanilla) {
        rtxremix$weatherRenderer = MinecraftRuntime.isRemixWorldRendering()
                ? MinecraftRuntime.renderer().getWeatherRenderer()
                : null;
        return rtxremix$weatherRenderer == null
                ? vanilla
                : rtxremix$weatherRenderer.beginCaptureFrame(
                        Minecraft.getInstance().gameRenderer.lightTexture(), vanilla);
    }

    @Inject(method = rtxremix$RENDER, at = @At("RETURN"))
    private void rtxremix$endWeatherCapture(CallbackInfo ci) {
        if (rtxremix$weatherRenderer != null) {
            rtxremix$weatherRenderer.endCaptureFrame();
            rtxremix$weatherRenderer = null;
        }
    }
}
