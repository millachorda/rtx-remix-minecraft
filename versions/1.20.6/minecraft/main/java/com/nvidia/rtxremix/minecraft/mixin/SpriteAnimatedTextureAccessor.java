/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Frame layout of an animated sprite's sheet, for {@code SpriteContentsUploadMixin}. */
@Mixin(SpriteContents.AnimatedTexture.class)
public interface SpriteAnimatedTextureAccessor {

    /** Column of {@code frameIndex} in the sheet, in frames. */
    @Invoker("getFrameX")
    int rtxremix$getFrameX(int frameIndex);

    /** Row of {@code frameIndex} in the sheet, in frames. */
    @Invoker("getFrameY")
    int rtxremix$getFrameY(int frameIndex);

    @Accessor("interpolateFrames")
    boolean rtxremix$interpolateFrames();
}
