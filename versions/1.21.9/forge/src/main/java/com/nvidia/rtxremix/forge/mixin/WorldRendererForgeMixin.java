/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.state.BlockBreakingRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Captures the block-breaking crack at Forge's model-data-aware draw call. */
@Mixin(LevelRenderer.class)
abstract class WorldRendererForgeMixin {
    /**
     * Captures the block-breaking crack where vanilla draws it, instead of letting
     * it fall into the OpenGL frame that Remix's image replaces.
     *
     * <p>Vanilla's matrix stack and consumer are deliberately not forwarded: the
     * stack is camera-relative and the consumer feeds the GL breaking overlay,
     * while the capture supplies an identity stack and its own crack projection so
     * the geometry stays block-local. When Remix declines, vanilla draws as usual.
     */
    @WrapOperation(
            method = "renderBlockDestroyAnimation",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBreakingTexture(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraftforge/client/model/data/ModelData;)V"
            ))
    private void rtxremix$captureBlockDamageInPlace(
            BlockRenderDispatcher blockRenderer,
            BlockState state,
            BlockPos pos,
            BlockAndTintGetter world,
            PoseStack matrices,
            VertexConsumer consumer,
            ModelData modelData,
            Operation<Void> original,
            @Local BlockBreakingRenderState breaking) {
        boolean captured = MinecraftRuntime.captureBlockDamageInPlace(
                pos,
                breaking.progress,
                (captureMatrices, captureConsumer) -> original.call(
                        blockRenderer, state, pos, world, captureMatrices, captureConsumer, modelData));
        if (!captured) {
            original.call(blockRenderer, state, pos, world, matrices, consumer, modelData);
        }
    }
}
