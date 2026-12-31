/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.loader;

import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Client members other loaders add to vanilla types. Every loader module supplies this class. */
public final class LoaderCompat {
    /** Whether the loader multiplies a quad's own vertex colour into its tint, as vanilla does not. */
    public static final boolean USES_BAKED_COLOR = false;

    private LoaderCompat() {
    }

    public static boolean shouldRenderFace(
            BlockAndTintGetter world, BlockPos neighborPos, BlockState state, BlockState neighbor, Direction side) {
        return Block.shouldRenderFace(state, neighbor, side);
    }
}
