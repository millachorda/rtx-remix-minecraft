/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which blocks the far-terrain LOD treats as canopy rather than ground: leaves,
 * logs and stems, wart blocks, and huge-mushroom blocks. The ground surface is
 * taken below them and they are drawn as a thin separate layer, so a tree does
 * not become a solid pillar down to the ground.
 */
public final class FarCanopyBlocks {
    private FarCanopyBlocks() {
    }

    public static boolean isCanopy(BlockState state) {
        return state.is(BlockTags.LEAVES)
                || state.is(BlockTags.LOGS)
                || state.is(BlockTags.WART_BLOCKS)
                || state.is(Blocks.RED_MUSHROOM_BLOCK)
                || state.is(Blocks.BROWN_MUSHROOM_BLOCK)
                || state.is(Blocks.MUSHROOM_STEM)
                || state.is(Blocks.SHROOMLIGHT)
                || state.is(Blocks.MANGROVE_ROOTS);
    }

    /** The {@link DirectQuadWriter} block flags of a block state. */
    public static int blockFlags(BlockState state) {
        return isCanopy(state) ? DirectQuadWriter.FLAG_CANOPY : 0;
    }
}
