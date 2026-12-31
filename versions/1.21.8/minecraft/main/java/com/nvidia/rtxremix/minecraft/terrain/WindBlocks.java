/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.AzaleaBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.HangingMossBlock;
import net.minecraft.world.level.block.HangingRootsBlock;
import net.minecraft.world.level.block.LeafLitterBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.VegetationBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** Which blocks the wind can move, and how each is held ({@link WindSway}). */
public final class WindBlocks {
    private WindBlocks() {
    }

    /** The {@link DirectQuadWriter} sway flags of the block at {@code pos}, 0 when wind does not move it. */
    public static int flags(BlockState state, BlockPos pos) {
        int kind = kind(state);
        return kind == 0 ? 0
                : DirectQuadWriter.FLAG_SWAY | kind | DirectQuadWriter.swayBlockY(pos.getY());
    }

    private static int kind(BlockState state) {
        if (state.is(BlockTags.LEAVES)) {
            return DirectQuadWriter.FLAG_SWAY;
        }
        Block block = state.getBlock();
        if (!state.getFluidState().isEmpty() || block instanceof AzaleaBlock
                || block instanceof MushroomBlock
                || block instanceof WaterlilyBlock
                || block instanceof LeafLitterBlock) {
            return 0;
        }
        if (block instanceof VineBlock
                || block instanceof GrowingPlantBlock
                || block instanceof HangingMossBlock) {
            return DirectQuadWriter.FLAG_SWAY_FAINT;
        }
        if (block instanceof HangingRootsBlock) {
            return DirectQuadWriter.FLAG_SWAY_ROOTED | DirectQuadWriter.FLAG_SWAY_HANGS;
        }
        if (!(block instanceof VegetationBlock)) {
            return 0;
        }
        boolean farHalf = state.hasProperty(DoublePlantBlock.HALF)
                && state.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER;
        return DirectQuadWriter.FLAG_SWAY_ROOTED | (farHalf ? DirectQuadWriter.FLAG_SWAY_FAR_HALF : 0);
    }
}
