/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;

/** Real {@link TextureAtlasSprite}s for key and UV-remap tests, with the atlas rectangle chosen by the test. */
final class SpriteFixtures {

    private SpriteFixtures() {}

    /**
     * A {@code size}-pixel square sprite at ({@code x}, {@code y}) in a square atlas of
     * {@code atlasSize} pixels. Every call allocates a new sprite, so two calls with the
     * same arguments are two identities, as two atlas stitches would be.
     */
    static TextureAtlasSprite sprite(int x, int y, int size, int atlasSize) {
        // The constructor is protected; an anonymous subclass reaches it without
        // widening access for the sake of a test.
        TextureAtlasSprite sprite = new TextureAtlasSprite(null,
                new TextureAtlasSprite.Info(new ResourceLocation("minecraft", "test/" + x + "_" + y),
                        size, size, AnimationMetadataSection.EMPTY),
                0, atlasSize, atlasSize, x, y, new NativeImage(size, size, false)) {};
        // The rectangle is fixed at construction and no test reads pixels, so the
        // off-heap image is released at once.
        sprite.close();
        return sprite;
    }
}
