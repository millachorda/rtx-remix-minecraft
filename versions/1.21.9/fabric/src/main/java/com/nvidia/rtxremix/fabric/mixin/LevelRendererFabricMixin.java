/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

import com.nvidia.rtxremix.fabric.RtxRemixMod;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stands in for the outline extraction event, which Fabric API has only from Minecraft 1.21.10 on. */
@Mixin(LevelRenderer.class)
public class LevelRendererFabricMixin {
    @Inject(method = "extractBlockOutline", at = @At("TAIL"))
    private void rtxremix$captureBlockOutline(Camera camera, LevelRenderState state, CallbackInfo ci) {
        RtxRemixMod.captureBlockOutline(camera);
    }
}
