/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The border Minecraft 26.3 leaves around each atlas slot.
 *
 * <p>{@code getX}/{@code getY} name the slot's corner; the sprite's pixels start
 * {@code padding} texels further in, where its UVs point, and the border repeats the
 * sprite's edge texels.
 */
@Mixin(TextureAtlasSprite.class)
public interface TextureAtlasSpriteAccessor {

    @Accessor("padding")
    int rtxremix$getPadding();
}
