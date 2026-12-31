/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import java.util.List;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelDataManager;

/** Forge rendering extensions for the canonical terrain emitter. */
public final class ForgeTerrainHooks implements MinecraftTerrainHooks.Hooks {

    @Override
    public void collectBlockParts(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            List<BlockModelPart> output) {
        // Forge's SectionCompiler asks the model for its layers and collects the parts of
        // each with the block's seed and the region's model data.
        ModelDataManager manager = world.getModelDataManager();
        ModelData data = model.getModelData(world, pos, state,
                manager != null ? manager.getAtOrEmpty(pos) : ModelData.EMPTY);
        for (ChunkSectionLayer layer : model.getRenderTypes(state, random, data)) {
            int first = output.size();
            random.setSeed(state.getSeed(pos));
            model.collectParts(random, output, data, layer);
            for (int i = first; i < output.size(); i++) {
                BlockModelPart part = output.get(i);
                if (blockPartLayer(part, state) != layer) {
                    output.set(i, new LayeredPart(part, layer));
                }
            }
        }
    }

    @Override
    public ChunkSectionLayer blockPartLayer(BlockModelPart part, BlockState state) {
        return part instanceof LayeredPart layered
                ? layered.layer()
                : ItemBlockRenderTypes.getChunkRenderType(state);
    }

    /** A part a model gave for a layer other than its block's own. */
    private record LayeredPart(BlockModelPart part, ChunkSectionLayer layer) implements BlockModelPart {
        @Override
        public List<BakedQuad> getQuads(Direction side) {
            return part.getQuads(side);
        }

        @Override
        public boolean useAmbientOcclusion() {
            return part.useAmbientOcclusion();
        }

        @Override
        public TextureAtlasSprite particleIcon() {
            return part.particleIcon();
        }
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        // The sprites and tint LiquidBlockRenderer.tesselate draws with.
        TextureAtlasSprite[] sprites = ForgeHooksClient.getFluidSprites(world, pos, state);
        output.set(sprites[0], sprites[1], resolveColor ? fluidColor(world, pos, state) : 0);
        return true;
    }

    @Override
    public int fluidColor(BlockAndTintGetter world, BlockPos pos, FluidState state) {
        return IClientFluidTypeExtensions.of(state).getTintColor(state, world, pos);
    }
}
