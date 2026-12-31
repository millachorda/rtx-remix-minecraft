/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.entity.UvMapping;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;

/** The sprite's own {@code getU}/{@code getV} implement {@link UvMapping}. */
@Mixin(TextureAtlasSprite.class)
public abstract class TextureAtlasSpriteMixin implements UvMapping {
}
