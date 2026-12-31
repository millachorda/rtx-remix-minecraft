/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions;
import net.minecraftforge.client.model.data.ModelData;

/** Forge rendering extensions for the canonical terrain emitter. */
public final class ForgeTerrainHooks implements MinecraftTerrainHooks.Hooks {
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final ThreadLocal<List<BlockModelPart>> PARTS =
            ThreadLocal.withInitial(ArrayList::new);

    @Override
    public boolean isCustomBlockModel(BlockStateModel model) {
        // Forge's section compiler collects the parts of every model per render type and
        // model data, and that path allocates no more than vanilla's, so none is singled out.
        return true;
    }

    @Override
    public boolean emitCustomBlockDirect(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockState state,
            BlockPos pos,
            Supplier<RandomSource> random,
            Predicate<Direction> cullTest,
            MinecraftTerrainHooks.BlockQuadOutput output) {
        ModelData modelData = model.getModelData(world, pos, state, ModelData.EMPTY);
        List<BlockModelPart> parts = PARTS.get();
        for (RenderType renderType : model.getRenderTypes(state, random.get(), modelData)) {
            String layer = BlockQuadEmitter.classifyRenderLayer(renderType);
            model.collectParts(random.get(), parts, modelData, renderType);
            try {
                for (int p = 0, partCount = parts.size(); p < partCount; p++) {
                    BlockModelPart part = parts.get(p);
                    for (Direction direction : DIRECTIONS) {
                        List<BakedQuad> quads = part.getQuads(direction);
                        if (quads.isEmpty() || cullTest.test(direction)) {
                            continue;
                        }
                        for (BakedQuad quad : quads) {
                            output.emit(quad, layer);
                        }
                    }
                    for (BakedQuad quad : part.getQuads(null)) {
                        output.emit(quad, layer);
                    }
                }
            } finally {
                parts.clear();
            }
        }
        return true;
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        IClientFluidTypeExtensions extensions = IClientFluidTypeExtensions.of(state);
        var stillId = extensions.getStillTexture(state, world, pos);
        var flowingId = extensions.getFlowingTexture(state, world, pos);
        if (stillId == null || flowingId == null) {
            return false;
        }
        var atlas = Minecraft.getInstance().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS);
        output.set(
                atlas.apply(stillId),
                atlas.apply(flowingId),
                resolveColor ? extensions.getTintColor(state, world, pos) : 0);
        return true;
    }

    @Override
    public int fluidColor(BlockAndTintGetter world, BlockPos pos, FluidState state) {
        return IClientFluidTypeExtensions.of(state).getTintColor(state, world, pos);
    }
}
