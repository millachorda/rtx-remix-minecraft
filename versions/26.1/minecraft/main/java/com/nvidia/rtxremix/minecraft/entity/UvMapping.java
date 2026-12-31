/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

/**
 * How a cuboid's own texture coordinates map into the texture it is painted with.
 *
 * <p>{@code TextureAtlasSpriteMixin} makes every atlas sprite one, so a captured cuboid
 * can carry either a sprite or a {@link GlintUvMapping}.
 */
public interface UvMapping {
    float getU(float offset);

    float getV(float offset);
}
