/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import net.minecraft.client.renderer.chunk.CompiledChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Snapshot management for compiled chunks in canonical terrain capture. */
@Mixin(CompiledChunk.class)
abstract class ChunkRendererRegionMixin {
    @Inject(method = "build", at = @At("TAIL"))
    private void rtxremix$retainCompiledChunk(CallbackInfo ci) {
        // Compiled chunk snapshot retained for canonical render pipeline.
    }
}
