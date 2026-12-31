/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import java.util.List;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.client.textures.FluidSpriteCache;

/** NeoForge rendering extensions for the canonical terrain emitter. */
public final class NeoForgeTerrainHooks implements MinecraftTerrainHooks.Hooks {

    @Override
    public void collectBlockParts(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            List<BlockModelPart> output) {
        // NeoForge's SectionCompiler selects parts through
        // this level-aware overload; it reads the region's model data, so a
        // custom model's position-dependent geometry matches the chunk mesh.
        model.collectParts(world, pos, state, random, output);
    }

    @Override
    public ChunkSectionLayer blockPartLayer(BlockModelPart part, BlockState state) {
        return part.getRenderType(state);
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        // The sprites and tint LiquidBlockRenderer.tesselate draws with.
        TextureAtlasSprite[] sprites = FluidSpriteCache.getFluidSprites(world, pos, state);
        output.set(sprites[0], sprites[1], resolveColor ? fluidColor(world, pos, state) : 0);
        return true;
    }

    @Override
    public int fluidColor(
            BlockAndTintGetter world, BlockPos pos, FluidState state) {
        return IClientFluidTypeExtensions.of(state).getTintColor(state, world, pos);
    }
}
