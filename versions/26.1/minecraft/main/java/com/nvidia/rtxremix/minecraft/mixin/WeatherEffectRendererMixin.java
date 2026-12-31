/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteBuffer;

/**
 * Hands vanilla's rain and snow to {@link RemixWeatherRenderer}, which draws
 * them over the composited Remix image, and suppresses vanilla's own weather
 * draw while Remix renders the world.
 *
 * <p>Vanilla builds the frame's weather quads once in {@code render}, rain
 * columns first and snow columns after them, and draws them right after. The
 * capture is taken from the uploaded stream; it is drawn only if vanilla then
 * reaches its weather draw. A loader's custom weather
 * renderer that replaces vanilla's draw does so before anything is captured, and
 * Remix shows no weather in that dimension because the custom renderer draws
 * under the Remix image.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    private static final String rtxremix$RENDER =
            "render(Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/client/renderer/state/level/WeatherRenderState;)V";
    /** NeoForge's overload, which vanilla's then only forwards to. */
    private static final String rtxremix$RENDER_WITH_LEVEL_STATE =
            "render(Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/client/renderer/state/level/WeatherRenderState;"
                    + "Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V";

    @Inject(method = {rtxremix$RENDER, rtxremix$RENDER_WITH_LEVEL_STATE}, at = @At("HEAD"))
    private void rtxremix$beginWeatherCapture(CallbackInfo ci) {
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.beginCaptureFrame(Minecraft.getInstance().gameRenderer.lightmap());
        }
    }

    @WrapOperation(
            method = {rtxremix$RENDER, rtxremix$RENDER_WITH_LEVEL_STATE},
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/VertexFormat;uploadImmediateVertexBuffer(Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/buffers/GpuBuffer;"
            ))
    private GpuBuffer rtxremix$captureWeatherVertices(
            VertexFormat format,
            ByteBuffer vertices,
            Operation<GpuBuffer> original,
            @Local(argsOnly = true) WeatherRenderState renderState) {
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.capture(
                    vertices,
                    DefaultVertexFormat.PARTICLE,
                    renderState.rainColumns.size(),
                    renderState.snowColumns.size());
        }
        return original.call(format, vertices);
    }

    /** The first thing vanilla does once the vertices are uploaded, before it opens its render pass. */
    @Inject(
            method = {rtxremix$RENDER, rtxremix$RENDER_WITH_LEVEL_STATE},
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;getDynamicUniforms()Lnet/minecraft/client/renderer/DynamicUniforms;"
            ),
            cancellable = true)
    private void rtxremix$replaceWeatherDraw(CallbackInfo ci) {
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.commitCapturedFrame();
            ci.cancel();
        }
    }

    private static RemixWeatherRenderer rtxremix$getWeatherRenderer() {
        if (!MinecraftRuntime.isRemixWorldRendering()) {
            return null;
        }
        return MinecraftRuntime.renderer().getWeatherRenderer();
    }
}
