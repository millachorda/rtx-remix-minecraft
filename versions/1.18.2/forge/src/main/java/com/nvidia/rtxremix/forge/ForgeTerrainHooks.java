/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandler;
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderHandlerRegistry;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Forge Renderer API adaptation for the canonical terrain emitter. */
public final class ForgeTerrainHooks implements MinecraftTerrainHooks.Hooks {
    private static final ThreadLocal<ForgeRenderContext> CONTEXT =
            ThreadLocal.withInitial(ForgeRenderContext::new);

    @Override
    public boolean isCustomBlockModel(BakedModel model) {
        return false;
    }

    @Override
    public List<SectionBlockData.BlockQuad> emitCustomBlock(
            BakedModel model,
            BlockAndTintGetter world,
            BlockState state,
            BlockPos pos,
            Supplier<RandomSource> random,
            Predicate<Direction> cullTest) {
        return null;
    }

    @Override
    public boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            MinecraftTerrainHooks.FluidVisuals output) {
        FluidRenderHandler handler =
                FluidRenderHandlerRegistry.INSTANCE.get(state.getType());
        if (handler == null) {
            return false;
        }
        var sprites = handler.getFluidSprites(world, pos, state);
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
        FluidRenderHandler handler =
                FluidRenderHandlerRegistry.INSTANCE.get(state.getType());
        return handler != null ? handler.getFluidColor(world, pos, state) : 0x3F76E4;
    }
}
