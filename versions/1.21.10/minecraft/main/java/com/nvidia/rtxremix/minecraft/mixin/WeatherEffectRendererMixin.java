/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.state.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands vanilla's rain and snow to {@link RemixWeatherRenderer}, which draws
 * them over the composited Remix image, and suppresses vanilla's own weather
 * draw while Remix renders the world.
 *
 * <p>Vanilla writes the frame's rain columns and then its snow columns in
 * {@code render}, each into its render type's shared buffer. While capturing, both
 * are written into one stream of this mixin's instead, so vanilla's buffers stay
 * empty and draw nothing. A loader's custom weather renderer that replaces vanilla's
 * draw does so before anything is written, and Remix shows no weather in that
 * dimension because the custom renderer draws under the Remix image.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    private static final String rtxremix$RENDER =
            "render(Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/client/renderer/state/WeatherRenderState;)V";
    /** NeoForge's overload, which vanilla's then only forwards to. */
    private static final String rtxremix$RENDER_WITH_LEVEL_STATE =
            "render(Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "Lnet/minecraft/world/phys/Vec3;"
                    + "Lnet/minecraft/client/renderer/state/WeatherRenderState;"
                    + "Lnet/minecraft/client/renderer/state/LevelRenderState;)V";

    /** The stream's storage, reused by every frame. */
    private @Nullable ByteBufferBuilder rtxremix$streamBytes;
    /** The frame's stream, or null while nothing has been written into it. */
    private @Nullable BufferBuilder rtxremix$stream;

    @Inject(method = {rtxremix$RENDER, rtxremix$RENDER_WITH_LEVEL_STATE}, at = @At("HEAD"))
    private void rtxremix$beginWeatherCapture(CallbackInfo ci) {
        if (rtxremix$stream != null) {
            // The frame that opened it threw before it was built.
            rtxremix$stream = null;
            rtxremix$streamBytes.discard();
        }
        RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
        if (weatherRenderer != null) {
            weatherRenderer.beginCaptureFrame(
                    Minecraft.getInstance().gameRenderer.lightTexture().getTextureView());
        }
    }

    @WrapOperation(
            method = {rtxremix$RENDER, rtxremix$RENDER_WITH_LEVEL_STATE},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;renderInstances(Lcom/mojang/blaze3d/vertex/VertexConsumer;Ljava/util/List;Lnet/minecraft/world/phys/Vec3;FIF)V"
            ))
    private void rtxremix$captureWeatherColumns(
            WeatherEffectRenderer renderer,
            VertexConsumer vanillaBuffer,
            List<?> columns,
            Vec3 cameraPosition,
            float maxAlpha,
            int radius,
            float intensity,
            Operation<Void> original) {
        VertexConsumer buffer = vanillaBuffer;
        if (rtxremix$getWeatherRenderer() != null) {
            if (rtxremix$streamBytes == null) {
                rtxremix$streamBytes = new ByteBufferBuilder(786432);
            }
            if (rtxremix$stream == null) {
                rtxremix$stream = new BufferBuilder(
                        rtxremix$streamBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            }
            buffer = rtxremix$stream;
        }
        original.call(renderer, buffer, columns, cameraPosition, maxAlpha, radius, intensity);
    }

    @Inject(method = {rtxremix$RENDER, rtxremix$RENDER_WITH_LEVEL_STATE}, at = @At("RETURN"))
    private void rtxremix$commitWeatherCapture(
            CallbackInfo ci, @Local(argsOnly = true) WeatherRenderState renderState) {
        BufferBuilder stream = rtxremix$stream;
        rtxremix$stream = null;
        if (stream == null) {
            return;
        }
        try (MeshData mesh = stream.build()) {
            RemixWeatherRenderer weatherRenderer = rtxremix$getWeatherRenderer();
            if (mesh == null || weatherRenderer == null) {
                return;
            }
            weatherRenderer.capture(
                    mesh.vertexBuffer(),
                    DefaultVertexFormat.PARTICLE,
                    renderState.rainColumns.size(),
                    renderState.snowColumns.size());
            weatherRenderer.commitCapturedFrame();
        }
    }

    private static @Nullable RemixWeatherRenderer rtxremix$getWeatherRenderer() {
        if (!MinecraftRuntime.isRemixWorldRendering()) {
            return null;
        }
        return MinecraftRuntime.renderer().getWeatherRenderer();
    }
}
