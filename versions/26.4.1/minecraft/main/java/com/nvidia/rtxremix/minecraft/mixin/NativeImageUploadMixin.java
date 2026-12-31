/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts the whole-image {@link NativeImage} upload to capture pixel data
 * for dynamic textures (maps, capes, player skins, etc.).
 *
 * <p>Minecraft 26.4 uploads every such texture through this one method, from an image it
 * closes right afterwards, so its HEAD is the capture point both for textures whose
 * pixels change after registration and for those uploaded just before it. Sprites and
 * glyphs write windows of a page through the longer overload and are not seen here.
 *
 * <p>Only stores pixels for textures that {@code TextureManagerMixin} registered
 * for tracking; all others are ignored with minimal overhead.
 */
@Mixin(NativeImage.class)
public class NativeImageUploadMixin {

    @Inject(method = "writeToGpuTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTexture;)V",
            at = @At("HEAD"))
    private void rtxremix$onUpload(CommandEncoder encoder, GpuTexture destination, CallbackInfo ci) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        NativeImage pixels = (NativeImage) (Object) this;
        if (pixels.isClosed()) return;
        DynamicTextureCache.captureFromUpload(destination, pixels);
    }
}
