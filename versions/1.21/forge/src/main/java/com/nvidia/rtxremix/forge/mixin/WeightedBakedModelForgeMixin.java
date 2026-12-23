/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.forge.ForgeTerrainHooks;
import net.minecraft.client.renderer.block.model.WeightedBakedModel;
import org.spongepowered.asm.mixin.Mixin;

/** Detects custom weighted models. */
@Mixin(WeightedBakedModel.class)
public abstract class WeightedBakedModelForgeMixin {
    // Extended model path detection via ForgeTerrainHooks
}
