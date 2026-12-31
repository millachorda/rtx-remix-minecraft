/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.opengl.GlTexture;

/**
 * A sample-only render-device handle over a GL texture the device did not create, here
 * the shared Remix output image {@link GlInterop} owns. Closing it never deletes the GL
 * texture: {@link GlTexture#close} and its last-view release would, so close only marks
 * this handle and the inherited closed flag stays false.
 *
 * <p>The declared format is only what the device validates against. Sampling reads the
 * image's real internal format, so an {@code GL_SRGB8_ALPHA8} image is sRGB-decoded on
 * sampling exactly as 1.21.1 decoded it when it bound the interop texture directly.
 */
final class InteropGlTexture extends GlTexture {
    private boolean released;

    InteropGlTexture(int glId, int width, int height) {
        super(GpuTexture.USAGE_TEXTURE_BINDING, "RTX Remix output (interop)",
                TextureFormat.RGBA8, width, height, 1, 1, glId);
        setAddressMode(AddressMode.CLAMP_TO_EDGE);
        setTextureFilter(FilterMode.LINEAR, false);
    }

    @Override
    public void close() {
        released = true;
    }

    @Override
    public boolean isClosed() {
        return released;
    }
}
