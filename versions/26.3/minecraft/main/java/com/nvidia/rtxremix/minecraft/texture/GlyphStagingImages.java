/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Remembers the CPU image behind each bitmap font's GPU staging buffer.
 *
 * <p>Minecraft 26.3 uploads a bitmap-font glyph as a GPU buffer-to-texture copy out of a
 * staging buffer that holds the font sheet's {@link NativeImage} bytes verbatim, so the
 * upload itself carries no CPU pixels to mirror. {@code BitmapFontImageMixin} records the
 * sheet when the staging buffer is created and {@code CommandEncoderGlyphUploadMixin}
 * reads the glyph's window from it. Keys are held weakly and a closed buffer is never
 * resolved: the font closes the image together with its buffer.
 */
public final class GlyphStagingImages {

    private static final Map<GpuBuffer, NativeImage> IMAGES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private GlyphStagingImages() {}

    /** Records that {@code buffer} holds the bytes of {@code image}. */
    public static void register(GpuBuffer buffer, NativeImage image) {
        IMAGES.put(buffer, image);
    }

    /** Forgets every staging buffer, for a session in which RTX Remix is disabled. */
    public static void clear() {
        IMAGES.clear();
    }

    /** The image whose bytes {@code buffer} holds, or null when it holds none or is closed. */
    public static NativeImage imageOf(GpuBuffer buffer) {
        if (buffer.isClosed()) {
            return null;
        }
        NativeImage image = IMAGES.get(buffer);
        return image == null || image.isClosed() ? null : image;
    }
}
