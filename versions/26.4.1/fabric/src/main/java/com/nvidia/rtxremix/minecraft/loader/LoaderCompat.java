/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.loader;

import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3fc;

/** Client members other loaders add to vanilla types. Every loader module supplies this class. */
public final class LoaderCompat {
    private static final Visibility UNCHANGED = () -> { };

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

    public static boolean hasMaterialFlag(
            BlockStateModel model, BlockAndTintGetter world, BlockPos pos, BlockState state, int flag) {
        return model.hasMaterialFlag(world, pos, state, RandomSource.create(state.getSeed(pos)), flag);
    }

    /** Fabric has no part-visibility hook, so there is nothing to apply or restore. */
    public static <S> Visibility beginModelVisibility(Model<? super S> model, S state) {
        return UNCHANGED;
    }

    public static void endModelVisibility(Visibility previous) {
        previous.reset();
    }

    public static RenderType solidBlockSheet() {
        return Sheets.cutoutBlockItemSheet();
    }

    /** Restores the visibility a model had before {@link #beginModelVisibility}. */
    @FunctionalInterface
    public interface Visibility {
        void reset();
    }
}
