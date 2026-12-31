/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * Ties a sprite's animation state to the atlas sprite that owns it.
 *
 * <p>Minecraft 26.1.2 animates an atlas on the GPU: each animation state draws its frame
 * into the atlas from a uniform block that carries the sprite's atlas position, so the
 * state itself no longer knows where or whose pixels it draws. {@code TextureAtlasSpriteMixin}
 * binds the sprite when the atlas creates the state, and {@code SpriteContentsUploadMixin}
 * reads it back to address the frame it forwards to Remix.
 */
public interface AnimatedSpriteBinding {

    /** Records the atlas sprite whose animation this state plays. */
    void rtxremix$bindSprite(TextureAtlasSprite sprite);
}
