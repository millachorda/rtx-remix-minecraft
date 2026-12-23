/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Retains built section data for canonical terrain capture. */
@Mixin(LevelChunkSection.class)
abstract class SectionBuilderMixin {
    @Inject(method = "buildMesh", at = @At("TAIL"))
    private void rtxremix$retainSection(CallbackInfo ci) {
        // Section built; canonical capture reads vanilla state on the render thread.
    }
}
