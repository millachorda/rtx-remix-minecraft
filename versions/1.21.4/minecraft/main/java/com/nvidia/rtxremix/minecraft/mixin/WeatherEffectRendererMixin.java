/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import java.util.List;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hands vanilla's rain and snow meshes to {@link RemixWeatherRenderer}, which draws them over
 * the composited Remix image, instead of letting them fall into the frame that image replaces.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    /** Entry point; vanilla returns from it before building anything in dry weather. */
    private static final String rtxremix$RENDER =
            "render(Lnet/minecraft/world/level/Level;Lnet/minecraft/client/renderer/MultiBufferSource;"
                    + "IFLnet/minecraft/world/phys/Vec3;)V";
    private static final String rtxremix$RENDER_COLUMNS =
            "render(Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/phys/Vec3;IF"
                    + "Ljava/util/List;Ljava/util/List;)V";

    private RemixWeatherRenderer rtxremix$weatherRenderer;
    private ResourceLocation rtxremix$weatherTexture;

    @Inject(method = rtxremix$RENDER, at = @At("HEAD"))
    private void rtxremix$beginWeatherCapture(
            Level level,
            MultiBufferSource vertexConsumers,
            int ticks,
            float tickDelta,
            Vec3 cameraPos,
            CallbackInfo ci) {
        rtxremix$weatherRenderer = rtxremix$getWeatherRenderer();
        rtxremix$weatherTexture = null;
        if (rtxremix$weatherRenderer != null) {
            rtxremix$weatherRenderer.beginCaptureFrame(
                    Minecraft.getInstance().gameRenderer.lightTexture());
        }
    }

    @WrapOperation(
            method = rtxremix$RENDER_COLUMNS,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/RenderType;weather(Lnet/minecraft/resources/ResourceLocation;Z)Lnet/minecraft/client/renderer/RenderType;"
            ))
    private RenderType rtxremix$captureWeatherTexture(
            ResourceLocation texture,
            boolean depthWrite,
            Operation<RenderType> original) {
        rtxremix$weatherTexture = texture;
        return original.call(texture, depthWrite);
    }

    /** Builds a captured mesh in a buffer of its own instead of vanilla's shared source. */
    @WrapOperation(
            method = rtxremix$RENDER_COLUMNS,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/MultiBufferSource;getBuffer(Lnet/minecraft/client/renderer/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"
            ))
    private VertexConsumer rtxremix$openWeatherMesh(
            MultiBufferSource vertexConsumers,
            RenderType layer,
            Operation<VertexConsumer> original) {
        return rtxremix$weatherRenderer == null
                ? original.call(vertexConsumers, layer)
                : Tesselator.getInstance().begin(layer.mode(), layer.format());
    }

    @Inject(method = "renderInstances", at = @At("RETURN"))
    private void rtxremix$captureWeatherMesh(
            VertexConsumer consumer,
            List<?> columns,
            Vec3 cameraPos,
            float maxAlpha,
            int radius,
            float rainLevel,
            CallbackInfo ci) {
        if (rtxremix$weatherRenderer != null && consumer instanceof BufferBuilder mesh) {
            rtxremix$weatherRenderer.capture(mesh.buildOrThrow(), rtxremix$weatherTexture);
        }
    }

    @Inject(method = rtxremix$RENDER, at = @At("RETURN"))
    private void rtxremix$endWeatherCapture(
            Level level,
            MultiBufferSource vertexConsumers,
            int ticks,
            float tickDelta,
            Vec3 cameraPos,
            CallbackInfo ci) {
        rtxremix$weatherRenderer = null;
        rtxremix$weatherTexture = null;
    }

    private static RemixWeatherRenderer rtxremix$getWeatherRenderer() {
        if (!MinecraftRuntime.isRemixWorldRendering()) {
            return null;
        }
        return MinecraftRuntime.renderer().getWeatherRenderer();
    }
}
