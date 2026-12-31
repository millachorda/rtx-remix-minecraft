/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.textures.TextureFormat;

/**
 * A sample-only render-device handle over a GL texture the device did not create, here
 * the images Remix shares with OpenGL ({@link GlInterop} owns them). Closing it never
 * deletes the GL texture, and the texture keeps the sampling parameters its owner set.
 *
 * <p>The declared format is only what the device validates against. Sampling reads the
 * image's real internal format.
 */
public final class InteropGlTexture extends GlTexture {
    public InteropGlTexture(int glId, int width, int height) {
        super("RTX Remix interop", TextureFormat.RGBA8, width, height, 1, glId);
        modesDirty = false;
    }

    @Override
    public void close() {
        closed = true;
    }
}
