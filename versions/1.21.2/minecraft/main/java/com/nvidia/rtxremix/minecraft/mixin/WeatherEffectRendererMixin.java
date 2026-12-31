/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.MeshData;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.minecraft.client.renderer.LightTexture;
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
            "render(Lnet/minecraft/world/level/Level;Lnet/minecraft/client/renderer/LightTexture;"
                    + "IFLnet/minecraft/world/phys/Vec3;)V";
    private static final String rtxremix$RENDER_COLUMNS =
            "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/world/phys/Vec3;IF"
                    + "Ljava/util/List;Ljava/util/List;)V";

    private RemixWeatherRenderer rtxremix$weatherRenderer;
    private ResourceLocation rtxremix$weatherTexture;

    @Inject(method = rtxremix$RENDER, at = @At("HEAD"))
    private void rtxremix$beginWeatherCapture(
            Level level,
            LightTexture lightTexture,
            int ticks,
            float tickDelta,
            Vec3 cameraPos,
            CallbackInfo ci) {
        rtxremix$weatherRenderer = rtxremix$getWeatherRenderer();
        rtxremix$weatherTexture = null;
        if (rtxremix$weatherRenderer != null) {
            rtxremix$weatherRenderer.beginCaptureFrame(lightTexture);
        }
    }

    @WrapOperation(
            method = rtxremix$RENDER_COLUMNS,
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;setShaderTexture(ILnet/minecraft/resources/ResourceLocation;)V"
            ))
    private void rtxremix$captureWeatherTexture(
            int textureUnit,
            ResourceLocation texture,
            Operation<Void> original) {
        if (rtxremix$weatherRenderer != null && textureUnit == 0) {
            rtxremix$weatherTexture = texture;
            return;
        }
        original.call(textureUnit, texture);
    }

    @WrapOperation(
            method = "renderInstances",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"
            ))
    private void rtxremix$captureWeatherDraw(
            MeshData buffer,
            Operation<Void> original) {
        if (rtxremix$weatherRenderer == null) {
            original.call(buffer);
            return;
        }
        rtxremix$weatherRenderer.capture(
                buffer,
                rtxremix$weatherTexture);
    }

    @Inject(method = rtxremix$RENDER, at = @At("RETURN"))
    private void rtxremix$endWeatherCapture(
            Level level,
            LightTexture lightTexture,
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
