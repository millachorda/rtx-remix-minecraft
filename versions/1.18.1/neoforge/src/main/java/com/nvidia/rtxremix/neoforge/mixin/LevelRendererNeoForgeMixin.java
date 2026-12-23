/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.CustomWeatherEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A dimension's {@link CustomWeatherEffectRenderer} that draws the weather itself skips
 * vanilla's weather draw, where {@code WeatherEffectRendererMixin} commits the Remix
 * capture. The capture vanilla's {@code prepare} took is then dropped here, so it never
 * outlives the frame. Remix weather stays off in such a dimension: the custom renderer
 * draws into vanilla's frame, which the Remix image covers.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererNeoForgeMixin {

    @WrapOperation(
            method = "executeClassicTransparency",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/CustomWeatherEffectRenderer;renderSnowAndRain("
                            + "Lnet/minecraft/client/renderer/state/level/LevelRenderState;"
                            + "Lnet/minecraft/client/renderer/state/level/WeatherRenderState;"
                            + "Lnet/minecraft/world/phys/Vec3;"
                            + "Lcom/mojang/renderpearl/api/commands/RenderPass;)Z"))
    private boolean rtxremix$discardCaptureForCustomWeather(
            CustomWeatherEffectRenderer custom,
            LevelRenderState levelRenderState,
            WeatherRenderState weatherRenderState,
            Vec3 cameraPos,
            RenderPass renderPass,
            Operation<Boolean> original) {
        boolean handled = original.call(custom, levelRenderState, weatherRenderState, cameraPos, renderPass);
        if (handled) {
            rtxremix$discardCapture();
        }
        return handled;
    }

    @WrapOperation(
            method = "executeOit",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/CustomWeatherEffectRenderer;renderSnowAndRainOit("
                            + "Lnet/minecraft/client/renderer/state/level/LevelRenderState;"
                            + "Lnet/minecraft/client/renderer/state/level/WeatherRenderState;"
                            + "Lnet/minecraft/world/phys/Vec3;"
                            + "Lnet/minecraft/client/renderer/oit/OitStage;"
                            + "Lcom/mojang/renderpearl/api/commands/RenderPass;)Z"))
    private boolean rtxremix$discardCaptureForCustomOitWeather(
            CustomWeatherEffectRenderer custom,
            LevelRenderState levelRenderState,
            WeatherRenderState weatherRenderState,
            Vec3 cameraPos,
            OitStage stage,
            RenderPass renderPass,
            Operation<Boolean> original) {
        boolean handled = original.call(custom, levelRenderState, weatherRenderState, cameraPos, stage, renderPass);
        if (handled) {
            rtxremix$discardCapture();
        }
        return handled;
    }

    private static void rtxremix$discardCapture() {
        if (!MinecraftRuntime.isRemixWorldRendering()) {
            return;
        }
        RemixRenderer renderer = MinecraftRuntime.renderer();
        RemixWeatherRenderer weather = renderer != null ? renderer.getWeatherRenderer() : null;
        if (weather != null) {
            weather.discardCapturedFrame();
        }
    }
}
