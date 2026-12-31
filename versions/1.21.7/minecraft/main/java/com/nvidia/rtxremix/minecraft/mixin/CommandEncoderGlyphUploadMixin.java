/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.opengl.GlCommandEncoder;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.textures.GpuTexture;
import com.nvidia.rtxremix.minecraft.texture.GlyphPageMirror;
import java.nio.IntBuffer;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Copies a glyph upload into its page mirror.
 *
 * <p>Minecraft writes every texture through the render device's command encoder.
 * Bitmap-font glyphs upload a window of the font's sheet, TrueType and built-in glyphs a
 * whole small image, and unihex glyphs a raw buffer of tightly packed rows. Only a write
 * inside a glyph upload scope is mirrored, so every other texture upload in the game costs
 * one static read.
 */
@Mixin(GlCommandEncoder.class)
public abstract class CommandEncoderGlyphUploadMixin {

    @Inject(method = "writeToTexture(Lcom/mojang/blaze3d/textures/GpuTexture;"
            + "Lcom/mojang/blaze3d/platform/NativeImage;IIIIIIII)V",
            at = @At("HEAD"))
    private void rtxremix$mirrorGlyphImage(GpuTexture destination, NativeImage source, int mipLevel,
                                           int depthOrLayer, int destX, int destY, int width, int height,
                                           int sourceX, int sourceY, CallbackInfo ci) {
        GlyphPageMirror page = GlyphPageMirror.uploadTarget();
        if (page == null || mipLevel != 0 || width <= 0 || height <= 0) {
            return;
        }
        int channels = source.format().components();
        int rowPitch = source.getWidth() * channels;
        long first = source.getPointer() + ((long) sourceY * source.getWidth() + sourceX) * channels;
        // The window's rows stride the whole image; the buffer spans only the bytes the
        // window touches, from its first pixel to the end of its last row.
        int span = (height - 1) * rowPitch + width * channels;
        page.blit(destX, destY, width, height, channels, MemoryUtil.memByteBuffer(first, span), rowPitch);
    }

    @Inject(method = "writeToTexture(Lcom/mojang/blaze3d/textures/GpuTexture;Ljava/nio/IntBuffer;"
            + "Lcom/mojang/blaze3d/platform/NativeImage$Format;IIIIII)V",
            at = @At("HEAD"))
    private void rtxremix$mirrorGlyphBuffer(GpuTexture destination, IntBuffer source, NativeImage.Format format,
                                            int mipLevel, int depthOrLayer, int destX, int destY,
                                            int width, int height, CallbackInfo ci) {
        GlyphPageMirror page = GlyphPageMirror.uploadTarget();
        if (page == null || mipLevel != 0 || width <= 0 || height <= 0) {
            return;
        }
        int channels = format.components();
        int rowPitch = width * channels;
        page.blit(destX, destY, width, height, channels,
                MemoryUtil.memByteBuffer(MemoryUtil.memAddress(source), height * rowPitch), rowPitch);
    }
}
