/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.util.SortedSet;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Captures the block-breaking crack at Forge's model-data-aware draw call. */
@Mixin(LevelRenderer.class)
abstract class WorldRendererForgeMixin {
    @Shadow
    @Final
    private Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress;

    /**
     * Captures the block-breaking crack where vanilla renders it, instead of letting it
     * fall into the OpenGL frame that Remix's image replaces.
     *
     * <p>Vanilla's matrix stack and consumer are deliberately not forwarded: the stack
     * is camera-relative and the consumer writes into the GL effect buffer, while the
     * capture supplies an identity stack and its own crack projection so the geometry
     * stays block-local. When Remix declines, vanilla renders as usual.
     */
    @WrapOperation(
            method = "renderBlockDestroyAnimation",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderBreakingTexture(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraftforge/client/model/data/ModelData;)V"
            ))
    private void rtxremix$captureBlockDamageInPlace(
            BlockRenderDispatcher blockRenderManager,
            BlockState state,
            BlockPos pos,
            BlockAndTintGetter world,
            PoseStack matrices,
            VertexConsumer vertexConsumer,
            ModelData modelData,
            Operation<Void> original) {
        boolean captured = MinecraftRuntime.captureBlockDamageInPlace(
                pos,
                rtxremix$blockBreakingStage(pos),
                (captureMatrices, captureConsumer) -> original.call(
                        blockRenderManager, state, pos, world, captureMatrices, captureConsumer, modelData));
        if (!captured) {
            original.call(blockRenderManager, state, pos, world, matrices, vertexConsumer, modelData);
        }
    }

    /**
     * The highest destroy stage among the actors breaking this block, read back from the
     * progress map because the wrapped call receives only the consumer vanilla built for
     * that stage. Vanilla reaches the wrapped call only after finding this position's set
     * non-empty, on the same thread, so the entry is present here.
     */
    @Unique
    private int rtxremix$blockBreakingStage(BlockPos pos) {
        SortedSet<BlockDestructionProgress> progressions = destructionProgress.get(pos.asLong());
        return progressions.last().getProgress();
    }
}
