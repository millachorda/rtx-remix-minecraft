/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.WeightedModelSelector;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;

/**
 * Baked model variant selection without per-call garbage. Mirrors the vanilla
 * WeightedBakedModel logic adapted for this mod's multipart handling.
 */
@Mixin(ModelBakery.class)
public abstract class WeightedBakedModelForgeMixin {

    @Shadow
    @Final
    private Map<String, BakedModel> modelMap;

    @Shadow
    @Final
    private RandomSource rand;

    @Inject(method = "getModelForState", at = @At("HEAD"), cancellable = true)
    private void rtxremix$getModelForState(BlockState state, CallbackInfoReturnable<BakedModel> cir) {
        String modelLoc = ModelBakery.makeModelLocation(state);
        BakedModel model = modelMap.get(modelLoc);
        if (model != null) {
            cir.setReturnValue(model);
        }
    }
}
