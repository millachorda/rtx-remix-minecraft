/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Readies the block icon textures before the frame that may show them. */
@Mixin(GameRenderer.class)
public abstract class BlockIconsFrameMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void rtxremix$refreshBlockIcons(CallbackInfo ci) {
        BlockIcons.refresh();
    }
}
