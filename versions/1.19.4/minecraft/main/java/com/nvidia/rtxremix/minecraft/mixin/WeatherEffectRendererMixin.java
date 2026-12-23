/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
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
 * <p>Vanilla builds the frame's weather quads once in {@code prepare}, rain
 * columns first and snow columns after them, and draws them later inside the
 * translucent pass. The capture is taken from the uploaded stream; it is drawn
 * only if vanilla then reaches its weather draw. A loader's custom weather
 * renderer that replaces vanilla's draw skips that commit; the loader adapter
 * (NeoForge's {@code LevelRendererNeoForgeMixin}) then discards the capture, and
 * Remix shows no weather in that dimension because the custom renderer draws
 * under the Remix image.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {

    @Inject(method = "prepare", at = @At("HEAD"))
    private void rtxremix$beginWeatherCapture(
            Vec3 cameraPos,
            WeatherRenderState renderState,
            CallbackInfo ci) {
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.beginCaptureFrame(Minecraft.getInstance().gameRenderer.lightmap());
        }
    }

    @WrapOperation(
            method = "prepare",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;uploadVertexBuffer(Ljava/nio/ByteBuffer;)V"
            ))
    private void rtxremix$captureWeatherVertices(
            WeatherEffectRenderer renderer,
            ByteBuffer vertices,
            Operation<Void> original,
            Vec3 cameraPos,
            WeatherRenderState renderState) {
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.capture(
                    vertices,
                    DefaultVertexFormat.PARTICLE,
                    renderState.rainColumns.size(),
                    renderState.snowColumns.size());
        }
        original.call(renderer, vertices);
    }

    @Inject(
            method = "render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"),
            cancellable = true)
    private void rtxremix$replaceWeatherDraw(
            WeatherRenderState renderState,
            RenderPass renderPass,
            CallbackInfo ci) {
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.commitCapturedFrame();
            ci.cancel();
        }
    }

    @Inject(method = "renderOit", at = @At("HEAD"), cancellable = true)
    private void rtxremix$replaceWeatherOitDraw(
            OitStage stage,
            WeatherRenderState renderState,
            RenderPass renderPass,
            CallbackInfo ci) {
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
