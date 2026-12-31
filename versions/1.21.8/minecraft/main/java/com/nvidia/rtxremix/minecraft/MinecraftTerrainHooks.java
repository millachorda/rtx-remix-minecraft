/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import java.util.List;
import java.util.Objects;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/** Loader rendering extensions used by the canonical terrain capture path. */
public final class MinecraftTerrainHooks {
    /** Reusable fluid-rendering result owned by the caller. */
    public static final class FluidVisuals {
        private TextureAtlasSprite still;
        private TextureAtlasSprite flowing;
        private int color;

        public TextureAtlasSprite still() {
            return still;
        }

        public TextureAtlasSprite flowing() {
            return flowing;
        }

        public int color() {
            return color;
        }

        public void set(TextureAtlasSprite still, TextureAtlasSprite flowing, int color) {
            this.still = still;
            this.flowing = flowing;
            this.color = color;
        }
    }

    public interface Hooks {
        /**
         * Adds the parts {@code model} draws at {@code pos} to {@code output},
         * exactly as the loader's chunk compiler selects them, so a loader's
         * position- or model-data-dependent geometry is captured too. The
         * random has already been seeded with the block's rendering seed.
         */
        void collectBlockParts(
                BlockStateModel model,
                BlockAndTintGetter world,
                BlockPos pos,
                BlockState state,
                RandomSource random,
                List<BlockModelPart> output);

        /**
         * The chunk layer the loader's block renderer draws {@code part} in.
         * Vanilla has one layer per block.
         */
        default ChunkSectionLayer blockPartLayer(BlockModelPart part, BlockState state) {
            return ItemBlockRenderTypes.getChunkRenderType(state);
        }

        /**
         * Populates caller-owned fluid visuals. Implementations may skip tint
         * resolution when {@code resolveColor} is false.
         */
        boolean fluidVisuals(
                BlockAndTintGetter world,
                BlockPos pos,
                FluidState state,
                boolean resolveColor,
                FluidVisuals output);

        int fluidColor(BlockAndTintGetter world, BlockPos pos, FluidState state);
    }

    private static volatile Hooks hooks;

    private MinecraftTerrainHooks() {
    }

    public static void install(Hooks value) {
        hooks = Objects.requireNonNull(value, "value");
    }

    /**
     * Collects a block model's parts through the installed loader, or through
     * vanilla's position-independent selection when no loader is installed.
     */
    @SuppressWarnings("deprecation")
    public static void collectBlockParts(
            BlockStateModel model,
            BlockAndTintGetter world,
            BlockPos pos,
            BlockState state,
            RandomSource random,
            List<BlockModelPart> output) {
        Hooks value = hooks;
        if (value != null) {
            value.collectBlockParts(model, world, pos, state, random, output);
        } else {
            model.collectParts(random, output);
        }
    }

    /** See {@link Hooks#blockPartLayer}. */
    public static ChunkSectionLayer blockPartLayer(BlockModelPart part, BlockState state) {
        Hooks value = hooks;
        return value != null
                ? value.blockPartLayer(part, state)
                : ItemBlockRenderTypes.getChunkRenderType(state);
    }

    public static boolean fluidVisuals(
            BlockAndTintGetter world,
            BlockPos pos,
            FluidState state,
            boolean resolveColor,
            FluidVisuals output) {
        Hooks value = hooks;
        return value != null
                && value.fluidVisuals(world, pos, state, resolveColor, output);
    }

    public static int fluidColor(
            BlockAndTintGetter world, BlockPos pos, FluidState state, int fallback) {
        Hooks value = hooks;
        return value == null ? fallback : value.fluidColor(world, pos, state);
    }
}
