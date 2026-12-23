/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.neoforge.NeoForgeTerrainHooks;
import net.minecraft.client.renderer.chunk.SectionBuilder;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hooks into section building for NeoForge. */
@Mixin(SectionBuilder.class)
public abstract class SectionBuilderNeoForgeMixin {
    @Inject(
        method = "buildGeometry",
        at = @At("HEAD")
    )
    private void rtxremix$onBuildGeometry(SectionRenderDispatcher.RenderSection section, CallbackInfo ci) {
        // NeoForgeTerrainHooks handles section compilation
    }
}