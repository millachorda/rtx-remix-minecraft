/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software.mixin;

import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The light map the software renderer whitens while solid geometry is drawn. */
@Mixin(LightTexture.class)
public interface LightTextureAccessor {
    @Accessor("target")
    TextureTarget rtxremix$getTarget();
}
