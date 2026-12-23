/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.forge.ForgeTerrainHooks;
import net.minecraft.client.renderer.block.model.MultipartBakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Detects custom multipart models. */
@Mixin(MultipartBakedModel.class)
public abstract class MultipartBakedModelForgeMixin {
    @Inject(
        method = "getQuads",
        at = @At("HEAD"),
        cancellable = true
    )
    private void rtxremix$redirectToExtendedPath(net.minecraft.world.level.block.state.BlockState state,
                                                net.minecraft.core.Direction direction,
                                                net.minecraft.util.RandomSource random,
                                                net.minecraftforge.client.model.data.ModelData modelData,
                                                net.minecraft.client.renderer.RenderType renderType,
                                                CallbackInfo ci) {
        // Check if this model has custom children that need extended rendering
        if (this instanceof ForgeTerrainHooks.ForgeModelComposition composition &&
                composition.rtxremix$hasCustomChildren()) {
            // Extended path will be taken via terrain hooks
        }
    }
}
