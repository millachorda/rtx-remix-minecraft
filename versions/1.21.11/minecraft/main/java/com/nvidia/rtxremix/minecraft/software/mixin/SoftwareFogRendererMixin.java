/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software.mixin;

import com.nvidia.rtxremix.minecraft.software.SoftwareHooks;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Copies the fog sent to the shaders. */
@Mixin(FogRenderer.class)
public class SoftwareFogRendererMixin {
    @Inject(
            method = "updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V",
            at = @At("HEAD"))
    private void rtxremix$keepFog(
            ByteBuffer buffer, int position, Vector4f color, float environmentalStart, float environmentalEnd,
            float renderDistanceStart, float renderDistanceEnd, float skyEnd, float cloudEnd, CallbackInfo ci) {
        SoftwareHooks.setFog(color, environmentalStart, environmentalEnd, renderDistanceStart, renderDistanceEnd);
    }
}
