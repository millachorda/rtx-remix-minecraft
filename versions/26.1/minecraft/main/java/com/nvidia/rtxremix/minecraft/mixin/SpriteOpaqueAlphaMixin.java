/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.texture.NearlyOpaque;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Makes a texture that is opaque in all but name opaque, before Minecraft decides whether it is translucent. */
@Mixin(SpriteContents.class)
public abstract class SpriteOpaqueAlphaMixin {
    @ModifyVariable(
            method = "<init>(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/resources/metadata/animation/FrameSize;Lcom/mojang/blaze3d/platform/NativeImage;"
                    + "Ljava/util/Optional;Ljava/util/List;Ljava/util/Optional;)V",
            at = @At("HEAD"), argsOnly = true)
    private static NativeImage rtxremix$closeAlpha(NativeImage image) {
        if (NearlyOpaque.test(image.getPixels())) {
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    image.setPixel(x, y, image.getPixel(x, y) | 0xFF000000);
                }
            }
        }
        return image;
    }
}
