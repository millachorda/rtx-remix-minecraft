/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.entity.EntityTextureSource;
import net.minecraft.util.ARGB;

/** Exposes a Minecraft native image through the canonical packed-pixel contract. */
public record NativeImagePixels(NativeImage image)
        implements BlockTextureManager.ImageResource, EntityTextureSource.PixelImage {
    public static NativeImagePixels of(NativeImage image) {
        return new NativeImagePixels(image);
    }

    @Override
    public int width() {
        return image.getWidth();
    }

    @Override
    public int height() {
        return image.getHeight();
    }

    @Override
    public int color(int x, int y) {
        return abgr(image, x, y);
    }

    /**
     * The pixel as stored, R in the low byte: what {@code getPixelRGBA} returned before
     * Minecraft 26.1.2 made the raw read private and {@code getPixel} return ARGB.
     * {@code toABGR} swaps red and blue back, so the value is bit-exact.
     */
    public static int abgr(NativeImage image, int x, int y) {
        return ARGB.toABGR(image.getPixel(x, y));
    }

    @Override
    public void close() {
        image.close();
    }
}
