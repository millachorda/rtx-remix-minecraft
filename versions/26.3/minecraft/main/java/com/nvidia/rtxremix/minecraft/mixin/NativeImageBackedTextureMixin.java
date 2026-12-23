/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.texture.DynamicTextureCache;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts {@link DynamicTexture#upload()} to capture pixel data
 * for dynamic textures (maps, capes, player skins, etc.).
 *
 * <p>{@code upload()} writes the texture's whole {@code NativeImage} to the GPU,
 * so its HEAD is the capture point for mutable textures whose pixels can change
 * after registration. A closed texture logs instead of uploading and keeps a
 * closed image, which is not read.
 *
 * <p>Only stores pixels for textures that {@code TextureManagerMixin} registered
 * for tracking; all others are ignored with minimal overhead.
 */
@Mixin(DynamicTexture.class)
public class NativeImageBackedTextureMixin {

    @Shadow
    private NativeImage pixels;

    @Inject(method = "upload", at = @At("HEAD"))
    private void rtxremix$onUpload(CallbackInfo ci) {
        if (RemixSupport.isDisabled()) {
            return;
        }
        if (pixels == null || pixels.isClosed()) return;
        DynamicTextureCache.captureFromUpload((AbstractTexture) (Object) this, pixels);
    }
}
