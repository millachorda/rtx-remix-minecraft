/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import it.unimi.dsi.fastutil.ints.IntList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.extensions.common.IClientBlockExtensions;
import net.neoforged.neoforge.client.fluid.FluidTintSource;

/** NeoForge rendering extensions for the canonical terrain emitter. */
public final class NeoForgeTerrainHooks implements MinecraftTerrainHooks.Hooks {

    @Override
    public void collectBlockParts(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            List<BlockStateModelPart> output) {
        // NeoForge's ModelBlockRenderer.tesselateBlock selects parts through
        // this level-aware overload; it reads the region's model data, so a
        // custom model's position-dependent geometry matches the chunk mesh.
        model.collectParts(world, pos, state, random, output);
    }

    @Override
    public void collectDynamicTintValues(
            BlockState state, BlockAndTintGetter world, BlockPos pos, IntList output) {
        // ModelBlockRenderer.computeTintColor's fallback for a block that
        // registered no BlockTintSource.
        IClientBlockExtensions.of(state).collectDynamicTintValues(state, world, pos, output);
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        FluidModel model = fluidModel(state);
        output.set(
                model.stillMaterial().sprite(),
                model.flowingMaterial().sprite(),
                resolveColor ? tint(model, world, pos, state) : 0);
        return true;
    }

    @Override
    public int fluidColor(
            BlockAndTintGetter world, BlockPos pos, FluidState state) {
        return tint(fluidModel(state), world, pos, state);
    }

    @Override
    public void compileSectionAsync(
            SectionRenderDispatcher.RenderSection section, RenderSectionRegion region, ClientLevel level) {
        // LevelExtractor.extract's section-update path gathers these per compile.
        section.compileAsync(region, ClientHooks.gatherAdditionalRenderers(section.getRenderOrigin(), level));
    }

    private static FluidModel fluidModel(FluidState state) {
        // The same set SectionCompiler is constructed with in
        // LevelRenderer.invalidateCompiledGeometry.
        return Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(state);
    }

    /** The tint FluidRenderer.tesselate applies; -1 (white) without a tint source. */
    private static int tint(
            FluidModel model, BlockAndTintGetter world, BlockPos pos, FluidState state) {
        FluidTintSource tintSource = model.fluidTintSource();
        return tintSource != null
                ? tintSource.colorInWorld(state, world.getBlockState(pos), world, pos)
                : -1;
    }
}
