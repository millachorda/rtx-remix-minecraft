/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBuildCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ChunkBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;

/**
 * Intercepts chunk section builds to capture block/fluid mesh data for
 * RTX Remix <b>inline</b>, piggybacking on MC's own block loop instead
 * of running a separate pass.
 *
 * <p>In 1.20.1 there is no {@code SectionCompiler}; section compilation is driven by
 * {@link net.minecraft.client.renderer.chunk.ChunkRenderDispatcher.RenderChunk.ChunkCompileTask#doTask}.
 * The capture hooks the same block/fluid calls that the section compiler invokes.
 *
 * <ul>
 *   <li>{@code isOpaqueFullCube} redirect: captures opacity bitmap,
 *       face masks, and light entries for every block, and emits the
 *       block's model quads directly to the Remix interleaved buffer.</li>
 *   <li>{@code getRenderType} redirect: reports every block invisible while
 *       capturing, so vanilla skips its layer buffers, matrix stack, and
 *       {@code renderBlock} for geometry that is never drawn.</li>
 *   <li>{@code renderFluid} redirect: emits fluid quads directly,
 *       skipping GL vertex generation.</li>
 *   <li>RETURN inject: finalises the section mesh data and enqueues it
 *       for the render thread.</li>
 * </ul>
 */
@Mixin(ChunkRenderDispatcher.RenderChunk.ChunkCompileTask.class)
public class SectionBuilderMixin {
    private static final String rtxremix$COMPILE_METHOD =
            "doTask(Lnet/minecraft/client/renderer/ChunkBufferBuilderPack;)Ljava/util/concurrent/CompletableFuture;";

    @Shadow
    private ChunkRenderDispatcher.RenderChunk rtxremix$chunk;

    // HEAD: init per-section emission state
    @Inject(method = rtxremix$COMPILE_METHOD, at = @At("HEAD"))
    private void rtxremix$onBuildHead(
            ChunkBufferBuilderPack buffers,
            CallbackInfoReturnable<?> cir) {
        BlockPos origin = rtxremix$chunk.getOrigin();
        RenderChunkRegion region = rtxremix$region(rtxremix$chunk);
        SectionBuildCapture.begin(
                SectionPos.of(origin.getX(), origin.getY(), origin.getZ()),
                region,
                Minecraft.getInstance().getBlockRenderDispatcher());
    }

    // isOpaqueFullCube: capture opacity / face masks / lights / quads
    @Redirect(method = rtxremix$COMPILE_METHOD,
              at = @At(value = "INVOKE",
                       target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean rtxremix$captureBlock(BlockState state, BlockGetter world, BlockPos pos) {
        return SectionBuildCapture.captureBlock(state, world, pos);
    }

    // While capturing, the block's quads were already emitted above, so vanilla's raster
    // path for it (layer buffer, matrix stack, renderBlock) is dead work. Reporting the
    // block invisible makes vanilla skip all of it.
    @Redirect(method = rtxremix$COMPILE_METHOD,
              at = @At(value = "INVOKE",
                       target = "Lnet/minecraft/world/level/block/state/BlockState;getRenderShape()Lnet/minecraft/world/level/block/RenderShape;"))
    private RenderShape rtxremix$renderTypeForVanilla(BlockState state) {
        return SectionBuildCapture.renderShapeForVanilla(state);
    }

    // renderFluid: emit fluid quads for Remix, skip GL
    @Redirect(method = rtxremix$COMPILE_METHOD,
              at = @At(value = "INVOKE",
                       target = "Lnet/minecraft/client/renderer/block/BlockRenderDispatcher;renderLiquid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/BlockAndTintGetter;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/material/FluidState;)V"))
    private void rtxremix$redirectFluid(BlockRenderDispatcher brm,
            BlockPos pos, BlockAndTintGetter world, VertexConsumer consumer,
            BlockState blockState, FluidState fluidState) {
        SectionBuildCapture.renderFluid(
                brm, pos, world, consumer, blockState, fluidState);
    }

    // RETURN: finalise mesh data and enqueue
    @Inject(method = rtxremix$COMPILE_METHOD, at = @At("RETURN"))
    private void rtxremix$onBuildReturn(
            ChunkBufferBuilderPack buffers,
            CallbackInfoReturnable<?> cir) {
        BlockPos origin = rtxremix$chunk.getOrigin();
        SectionBuildCapture.end(
                SectionPos.of(origin.getX(), origin.getY(), origin.getZ()));
    }

    /**
     * Reads the {@code RenderChunkRegion} held by the chunk's {@code RebuildTask}.
     * Mirrors {@link RebuildTaskMixin#rtxremix$region}; the two mixins both target
     * {@code doTask} but cannot share private state, so each re-reads it.
     */
    private static RenderChunkRegion rtxremix$region(ChunkRenderDispatcher.RenderChunk chunk) {
        try {
            Field rebuildTaskField = chunk.getClass().getDeclaredField("field_20834");
            rebuildTaskField.setAccessible(true);
            Object rebuildTask = rebuildTaskField.get(chunk);
            if (rebuildTask == null) {
                return null;
            }
            Field regionField = rebuildTask.getClass().getDeclaredField("field_20838");
            regionField.setAccessible(true);
            return (RenderChunkRegion) regionField.get(rebuildTask);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to access RebuildTask.region via reflection", e);
        }
    }
}