/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.neoforge.NeoForgeTerrainHooks;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks into level rendering for NeoForge. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererNeoForgeMixin {
    @Inject(
        method = "compileAll",
        at = @At("HEAD")
    )
    private void rtxremix$onCompileAll(CallbackInfo ci) {
        // NeoForgeTerrainHooks handles section compilation
    }
}