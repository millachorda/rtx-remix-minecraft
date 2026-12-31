/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.loader;

import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3fc;

/** Client members other loaders add to vanilla types. Every loader module supplies this class. */
public final class LoaderCompat {
    private LoaderCompat() {
    }

    /** Vanilla quads carry no vertex colour: white. */
    public static int quadColor(BakedQuad quad, int vertex) {
        return -1;
    }

    /** Vanilla quads carry no vertex normal; see {@link #isNormalUnspecified}. */
    public static int quadNormal(BakedQuad quad, int vertex) {
        return 0;
    }

    public static boolean isNormalUnspecified(int packedNormal) {
        return (packedNormal & 0x00FFFFFF) == 0;
    }

    /** Signed normalized bytes, x in the lowest. */
    public static int packNormal(Vector3fc normal) {
        return packComponent(normal.x()) | packComponent(normal.y()) << 8 | packComponent(normal.z()) << 16;
    }

    private static int packComponent(float value) {
        return (int) (Math.clamp(value, -1.0F, 1.0F) * 127.0F) & 0xFF;
    }

    public static boolean shouldRenderFace(
            BlockAndTintGetter world, BlockPos neighborPos, BlockState state, BlockState neighbor, Direction side) {
        return Block.shouldRenderFace(state, neighbor, side);
    }
}
