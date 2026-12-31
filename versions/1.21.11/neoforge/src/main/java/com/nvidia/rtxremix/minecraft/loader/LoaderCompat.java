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
import net.neoforged.neoforge.client.model.quad.BakedNormals;
import org.joml.Vector3fc;

/** Client members NeoForge adds to vanilla types. Every loader module supplies this class. */
public final class LoaderCompat {
    private LoaderCompat() {
    }

    /** A baked quad's own ARGB vertex colour. */
    public static int quadColor(BakedQuad quad, int vertex) {
        return quad.bakedColors().color(vertex);
    }

    /** A baked quad's packed vertex normal; see {@link #isNormalUnspecified}. */
    public static int quadNormal(BakedQuad quad, int vertex) {
        return quad.bakedNormals().normal(vertex);
    }

    public static boolean isNormalUnspecified(int packedNormal) {
        return BakedNormals.isUnspecified(packedNormal);
    }

    public static int packNormal(Vector3fc normal) {
        return BakedNormals.pack(normal);
    }

    public static boolean shouldRenderFace(
            BlockAndTintGetter world, BlockPos neighborPos, BlockState state, BlockState neighbor, Direction side) {
        return Block.shouldRenderFace(world, neighborPos, state, neighbor, side);
    }
}
