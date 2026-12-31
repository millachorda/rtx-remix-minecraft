/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Fabric rendering extensions for the canonical terrain emitter. */
public final class FabricTerrainHooks implements MinecraftTerrainHooks.Hooks {

    // shortcut: a model that overrides FabricBlockStateModel.emitQuads is captured through its
    // vanilla parts only; emit through Renderer.quadEmitter when a mod's model needs its mesh.
    @Override
    public void collectBlockParts(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            List<BlockStateModelPart> output) {
        model.collectParts(random, output);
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
                resolveColor ? tint(model, world, pos) : 0);
        return true;
    }

    @Override
    public int fluidColor(BlockAndTintGetter world, BlockPos pos, FluidState state) {
        return tint(fluidModel(state), world, pos);
    }

    private static FluidModel fluidModel(FluidState state) {
        return Minecraft.getInstance().getModelManager().getFluidStateModelSet().get(state);
    }

    /** The tint FluidRenderer.tesselate applies; -1 (white) without a tint source. */
    private static int tint(FluidModel model, BlockAndTintGetter world, BlockPos pos) {
        BlockTintSource source = model.tintSource();
        return source != null ? source.colorInWorld(world.getBlockState(pos), world, pos) : -1;
    }
}
