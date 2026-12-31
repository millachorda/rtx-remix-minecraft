/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software.mixin;

import com.nvidia.rtxremix.minecraft.software.SoftwareMode;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells the software renderer which sections changed. */
@Mixin(LevelExtractor.class)
public class SoftwareLevelExtractorMixin {
    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void rtxremix$sectionDirty(int x, int y, int z, boolean important, CallbackInfo ci) {
        SoftwareMode.markDirty(x, y, z);
    }
}
