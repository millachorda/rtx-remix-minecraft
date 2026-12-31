/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.neoforge.NeoForgeTerrainHooks;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lends the terrain hooks the model data this task snapshotted on the render thread, while it
 * compiles. The region the later NeoForge releases carry it in has none here.
 */
@Mixin(SectionRenderDispatcher.RenderSection.RebuildTask.class)
abstract class RebuildTaskNeoForgeMixin {
    @Inject(method = "compile", at = @At("HEAD"))
    private void rtxremix$lendModelData(
            float cameraX,
            float cameraY,
            float cameraZ,
            SectionBufferBuilderPack buffers,
            CallbackInfoReturnable<?> cir) {
        NeoForgeTerrainHooks.lendModelData(
                ((SectionRenderDispatcher.RenderSection.RebuildTask) (Object) this)::getModelData);
    }

    @Inject(method = "compile", at = @At("RETURN"))
    private void rtxremix$returnModelData(
            float cameraX,
            float cameraY,
            float cameraZ,
            SectionBufferBuilderPack buffers,
            CallbackInfoReturnable<?> cir) {
        NeoForgeTerrainHooks.lendModelData(null);
    }
}
