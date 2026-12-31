/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import com.nvidia.rtxremix.minecraft.texture.GlyphPageMirror;
import com.nvidia.rtxremix.minecraft.texture.GlyphStagingImages;
import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Copies a glyph upload into its page mirror.
 *
 * <p>Minecraft 26.3 writes every texture through the render device's command encoder.
 * TrueType, unihex and built-in glyphs upload CPU pixels, and every such write, from a
 * {@link NativeImage} or a raw buffer, ends in the {@link ByteBuffer} overload of
 * {@code writeToTexture}, whose arguments are the destination slot and size over tightly
 * packed rows. Bitmap-font glyphs instead copy a window of the font sheet out of a GPU
 * staging buffer; the sheet those bytes came from is resolved through
 * {@link GlyphStagingImages}. Only a write inside a glyph upload scope is mirrored, so
 * every other texture upload in the game costs one static read.
 */
@Mixin(FrontendCommandEncoder.class)
public abstract class CommandEncoderGlyphUploadMixin {

    @Inject(method = "writeToTexture(Lcom/mojang/renderpearl/api/textures/GpuTexture;Ljava/nio/ByteBuffer;IIIIII)V",
            at = @At("HEAD"))
    private void rtxremix$mirrorGlyphWrite(GpuTexture destination, ByteBuffer source, int mipLevel,
                                           int depthOrLayer, int destX, int destY, int width, int height,
                                           CallbackInfo ci) {
        GlyphPageMirror page = GlyphPageMirror.uploadTarget();
        if (page == null || mipLevel != 0 || width <= 0 || height <= 0) {
            return;
        }
        int channels = destination.getFormat().blockSize();
        page.blit(destX, destY, width, height, channels, source, width * channels);
    }

    @Inject(method = "copyBufferToTexture", at = @At("HEAD"))
    private void rtxremix$mirrorGlyphCopy(GpuBufferSlice source, int sourceX, int sourceY,
                                          int sourceWidth, int sourceHeight, GpuTexture destination,
                                          int destinationX, int destinationY, int copyWidth, int copyHeight,
                                          int mipLevel, int arrayLayer, CallbackInfo ci) {
        GlyphPageMirror page = GlyphPageMirror.uploadTarget();
        if (page == null || mipLevel != 0 || copyWidth <= 0 || copyHeight <= 0) {
            return;
        }
        NativeImage sheet = GlyphStagingImages.imageOf(source.buffer());
        if (sheet == null) {
            return;
        }
        int channels = destination.getFormat().blockSize();
        int rowPitch = sourceWidth * channels;
        long first = sheet.getPointer() + source.offset()
                + ((long) sourceY * sourceWidth + sourceX) * channels;
        // The window's rows stride the whole sheet; the buffer spans only the bytes the
        // window touches, from its first pixel to the end of its last row.
        int span = (copyHeight - 1) * rowPitch + copyWidth * channels;
        page.blit(destinationX, destinationY, copyWidth, copyHeight, channels,
                MemoryUtil.memByteBuffer(first, span), rowPitch);
    }
}
