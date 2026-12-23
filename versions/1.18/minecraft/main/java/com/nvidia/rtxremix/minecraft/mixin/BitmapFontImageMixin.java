/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.nvidia.rtxremix.minecraft.texture.GlyphStagingImages;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Records which font sheet a bitmap font's GPU staging buffer was filled from.
 *
 * <p>A bitmap-font glyph reaches its page as a buffer-to-texture copy out of this
 * buffer, whose bytes are the sheet image's bytes; see {@link GlyphStagingImages}.
 */
@Mixin(targets = "net.minecraft.client.gui.font.providers.BitmapProvider$ImageDataHolder")
public abstract class BitmapFontImageMixin {

    @Shadow @Final private NativeImage image;

    @Inject(method = "gpuData", at = @At("RETURN"))
    private void rtxremix$rememberSheet(CallbackInfoReturnable<GpuBuffer> cir) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        GlyphStagingImages.register(cir.getReturnValue(), image);
    }
}
