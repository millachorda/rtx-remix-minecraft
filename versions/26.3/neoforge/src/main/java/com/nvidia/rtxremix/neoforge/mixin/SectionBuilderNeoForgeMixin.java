/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.mojang.blaze3d.vertex.VertexSorting;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBuildCapture;
import java.util.List;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.event.AddSectionGeometryEvent;
import net.neoforged.neoforge.client.fluid.CustomFluidRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts chunk section builds to capture block/fluid mesh data for
 * RTX Remix <b>inline</b>, piggybacking on MC's own block loop instead of
 * running a separate pass. This is the terrain capture path on NeoForge: its
 * five-argument {@code compile} overload holds the loop, and the vanilla
 * four-argument one only delegates to it.
 *
 * <ul>
 *   <li>{@code RenderSectionRegion.getBlockState} redirect: reads every block
 *       of the loop, air included, and captures its opacity bitmap, face
 *       masks, and light entries, and emits the block's model quads directly
 *       to the Remix interleaved buffer.</li>
 *   <li>{@code getRenderShape} redirect: reports every block invisible while
 *       capturing, so vanilla skips its layer buffers and
 *       {@code tesselateBlock} for geometry that is never drawn.</li>
 *   <li>{@code CustomFluidRenderer.renderFluid} redirect: keeps a loader's
 *       fluid renderer out of a capture build, as 1.21.1 did.</li>
 *   <li>{@code FluidRenderer.tesselate} redirect: emits fluid quads directly,
 *       skipping vanilla vertex generation.</li>
 *   <li>RETURN inject: finalises the section mesh data and enqueues it
 *       for the render thread.</li>
 * </ul>
 */
@Mixin(SectionCompiler.class)
public class SectionBuilderNeoForgeMixin {
    private static final String rtxremix$COMPILE_METHOD =
            "compile(Lnet/minecraft/core/SectionPos;"
                    + "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;"
                    + "Lcom/mojang/blaze3d/vertex/VertexSorting;"
                    + "Lnet/minecraft/client/renderer/SectionBufferBuilderPack;"
                    + "Ljava/util/List;)"
                    + "Lnet/minecraft/client/renderer/chunk/SectionCompiler$Results;";

    @Shadow
    @Final
    private boolean cutoutLeaves;

    @Shadow
    @Final
    private BlockStateModelSet blockModelSet;

    @Shadow
    @Final
    private BlockColors blockColors;

    // HEAD: init per-section emission state with the compiler's own model set,
    // colors, and leaves option
    @Inject(method = rtxremix$COMPILE_METHOD, at = @At("HEAD"))
    private void rtxremix$onBuildHead(
            SectionPos sectionPos,
            RenderSectionRegion renderRegion,
            VertexSorting vertexSorter,
            SectionBufferBuilderPack allocatorStorage,
            List<AddSectionGeometryEvent.AdditionalSectionRenderer> additionalRenderers,
            CallbackInfoReturnable<SectionCompiler.Results> cir) {
        SectionBuildCapture.begin(
                sectionPos, renderRegion, this.blockModelSet, this.blockColors, this.cutoutLeaves);
    }

    // getBlockState: capture opacity / face masks / lights / quads. The loop's
    // only region read, made for every position before its air check.
    @Redirect(
            method = rtxremix$COMPILE_METHOD,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;"
                            + "getBlockState(Lnet/minecraft/core/BlockPos;)"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState rtxremix$captureBlock(RenderSectionRegion region, BlockPos pos) {
        return SectionBuildCapture.captureBlock(region, pos);
    }

    // While capturing, the block's quads were already emitted above, so vanilla's
    // raster path for it (layer buffer, tesselateBlock) is dead work. Reporting the
    // block invisible makes vanilla skip all of it.
    @Redirect(
            method = rtxremix$COMPILE_METHOD,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "getRenderShape()Lnet/minecraft/world/level/block/RenderShape;"))
    private RenderShape rtxremix$renderTypeForVanilla(BlockState state) {
        return SectionBuildCapture.renderShapeForVanilla(state);
    }

    // A capture build emits every fluid itself; a loader renderer that claimed
    // the fluid would otherwise leave Remix without it.
    @Redirect(
            method = rtxremix$COMPILE_METHOD,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/fluid/CustomFluidRenderer;"
                            + "renderFluid(Lnet/minecraft/client/renderer/block/FluidRenderer;"
                            + "Lnet/minecraft/world/level/material/FluidState;"
                            + "Lnet/minecraft/client/renderer/block/BlockAndTintGetter;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/client/renderer/block/FluidRenderer$Output;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean rtxremix$customFluidRenderer(
            CustomFluidRenderer customRenderer,
            FluidRenderer fluidRenderer,
            FluidState fluidState,
            BlockAndTintGetter world,
            BlockPos pos,
            FluidRenderer.Output output,
            BlockState blockState) {
        return SectionBuildCapture.allowCustomFluidRenderer()
                && customRenderer.renderFluid(
                        fluidRenderer, fluidState, world, pos, output, blockState);
    }

    // tesselate: emit fluid quads for Remix, skip vanilla vertices
    @Redirect(
            method = rtxremix$COMPILE_METHOD,
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/block/FluidRenderer;"
                            + "tesselate(Lnet/minecraft/client/renderer/block/BlockAndTintGetter;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/client/renderer/block/FluidRenderer$Output;"
                            + "Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/material/FluidState;)V"))
    private void rtxremix$redirectFluid(
            FluidRenderer fluidRenderer,
            BlockAndTintGetter world,
            BlockPos pos,
            FluidRenderer.Output output,
            BlockState blockState,
            FluidState fluidState) {
        SectionBuildCapture.renderFluid(
                fluidRenderer, world, pos, output, blockState, fluidState);
    }

    // RETURN: finalise mesh data and enqueue
    @Inject(method = rtxremix$COMPILE_METHOD, at = @At("RETURN"))
    private void rtxremix$onBuildReturn(
            SectionPos sectionPos,
            RenderSectionRegion renderRegion,
            VertexSorting vertexSorter,
            SectionBufferBuilderPack allocatorStorage,
            List<AddSectionGeometryEvent.AdditionalSectionRenderer> additionalRenderers,
            CallbackInfoReturnable<SectionCompiler.Results> cir) {
        SectionBuildCapture.end(sectionPos);
    }
}
