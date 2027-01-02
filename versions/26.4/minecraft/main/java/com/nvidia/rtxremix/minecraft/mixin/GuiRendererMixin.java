/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the cached GUI icons again when RTX, the setting, or the block textures change. */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Shadow
    private void invalidateItemAtlas() {
        throw new AssertionError();
    }

    @Inject(method = "prepareItemElements", at = @At("HEAD"))
    private void rtxremix$refreshBlockIcons(CallbackInfo ci) {
        if (BlockIcons.refresh()) {
            invalidateItemAtlas();
        }
    }
}
