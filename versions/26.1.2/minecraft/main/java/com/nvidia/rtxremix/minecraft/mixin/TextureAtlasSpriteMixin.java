/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.nvidia.rtxremix.minecraft.entity.UvMapping;
import com.nvidia.rtxremix.minecraft.texture.AnimatedSpriteBinding;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Binds each animation state the atlas creates to its sprite; see {@link AnimatedSpriteBinding}.
 * The sprite's own {@code getU}/{@code getV} implement {@link UvMapping}.
 */
@Mixin(TextureAtlasSprite.class)
public abstract class TextureAtlasSpriteMixin implements UvMapping {

    @Inject(method = "createAnimationState", at = @At("RETURN"))
    private void rtxremix$bindAnimationState(GpuBufferSlice uboSlice, int spriteUboSize,
                                             CallbackInfoReturnable<SpriteContents.AnimationState> cir) {
        SpriteContents.AnimationState state = cir.getReturnValue();
        if (state != null) {
            ((AnimatedSpriteBinding) (Object) state)
                    .rtxremix$bindSprite((TextureAtlasSprite) (Object) this);
        }
    }
}
