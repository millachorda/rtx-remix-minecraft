/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import java.util.List;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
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
            List<BlockModelPart> output) {
        model.collectParts(random, output);
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        FluidRenderHandler handler = FluidRenderHandlerRegistry.INSTANCE.get(state.getType());
        if (handler == null) {
            return false;
        }
        TextureAtlasSprite[] sprites = handler.getFluidSprites(world, pos, state);
        if (sprites == null || sprites.length < 2) {
            return false;
        }
        output.set(
                sprites[0],
                sprites[1],
                resolveColor ? handler.getFluidColor(world, pos, state) : 0);
        return true;
    }

    @Override
    public int fluidColor(BlockAndTintGetter world, BlockPos pos, FluidState state) {
        FluidRenderHandler handler = FluidRenderHandlerRegistry.INSTANCE.get(state.getType());
        return handler != null ? handler.getFluidColor(world, pos, state) : -1;
    }
}
