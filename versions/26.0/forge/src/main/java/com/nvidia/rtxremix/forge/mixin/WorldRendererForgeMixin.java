/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.renderer.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks into world rendering for Remix terrain capture. */
@Mixin(WorldRenderer.class)
public abstract class WorldRendererForgeMixin {

    @Inject(
        method = "render",
        at = @At("HEAD")
    )
    private void rtxremix$onRenderBegin(float partialTick, CallbackInfo ci) {
        // Hook into world rendering
    }
}
