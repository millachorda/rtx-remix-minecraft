/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.loader;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Client members NeoForge adds to vanilla types. Every loader module supplies this class. */
public final class LoaderCompat {
    private LoaderCompat() {
    }

    public static boolean shouldRenderFace(
            BlockAndTintGetter world, BlockPos neighborPos, BlockState state, BlockState neighbor, Direction side) {
        return Block.shouldRenderFace(world, neighborPos, state, neighbor, side);
    }
}
