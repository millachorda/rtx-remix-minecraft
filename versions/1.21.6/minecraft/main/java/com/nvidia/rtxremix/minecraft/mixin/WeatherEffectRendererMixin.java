/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.weather.RemixWeatherRenderer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Hands vanilla's rain and snow to {@link RemixWeatherRenderer}, which draws
 * them over the composited Remix image, and suppresses vanilla's own weather
 * draw while Remix renders the world.
 *
 * <p>Vanilla writes the frame's rain columns and then its snow columns into the
 * frame's buffer source. While Remix renders the world they are written into one
 * stream of this mixin's own instead, which vanilla never draws. A loader's custom
 * weather renderer that replaces vanilla's draw does so before this method runs, and
 * Remix shows no weather in that dimension because the custom renderer draws
 * under the Remix image.
 */
@Mixin(WeatherEffectRenderer.class)
public abstract class WeatherEffectRendererMixin {
    @Unique
    private static final int rtxremix$INITIAL_BYTES = 1 << 16;

    /** Holds the frame's columns until the renderer has copied them; grows with the weather radius. */
    @Unique
    private ByteBufferBuilder rtxremix$columnBytes;

    @WrapMethod(
            method = "render(Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/world/phys/Vec3;"
                    + "IFLjava/util/List;Ljava/util/List;)V")
    private void rtxremix$captureWeather(
            MultiBufferSource buffers, Vec3 camera, int radius, float rainLevel,
            List<?> rainColumns,
            List<?> snowColumns,
            Operation<Void> original) {
        if (!MinecraftRuntime.isRemixWorldRendering()) {
            original.call(buffers, camera, radius, rainLevel, rainColumns, snowColumns);
            return;
        }
        RemixWeatherRenderer weatherRenderer = MinecraftRuntime.renderer().getWeatherRenderer();
        weatherRenderer.beginCaptureFrame(
                Minecraft.getInstance().gameRenderer.lightTexture().getTextureView());
        if (rtxremix$columnBytes == null) {
            rtxremix$columnBytes = new ByteBufferBuilder(rtxremix$INITIAL_BYTES);
        }
        BufferBuilder columns = new BufferBuilder(
                rtxremix$columnBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
        MultiBufferSource capture = layer -> columns;
        original.call(capture, camera, radius, rainLevel, rainColumns, snowColumns);
        try (MeshData mesh = columns.build()) {
            if (mesh != null) {
                weatherRenderer.capture(mesh.vertexBuffer(), DefaultVertexFormat.PARTICLE,
                        rainColumns.size(), snowColumns.size());
                weatherRenderer.commitCapturedFrame();
            }
        }
    }
}
