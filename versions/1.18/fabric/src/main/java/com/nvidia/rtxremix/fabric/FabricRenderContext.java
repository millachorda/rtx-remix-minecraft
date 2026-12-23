/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Quad output adapter for Fabric's FabricBakedModel. */
final class FabricRenderContext implements SectionBlockData.BlockQuadOutput {
    private final List<SectionBlockData.BlockQuad> quads = new ArrayList<>();
    private BlockPos pos;
    private BlockAndTintGetter world;
    private BlockState state;
    private boolean cullBackfaces;

    @Override
    public void prepare(BlockAndTintGetter world, BlockState state, BlockPos pos, boolean cullBackfaces) {
        this.world = world;
        this.state = state;
        this.pos = pos;
        this.cullBackfaces = cullBackfaces;
        quads.clear();
    }

    @Override
    public void quad(float x1, float y1, float z1, float x2, float y2, float z2,
                     float u1, float v1, float u2, float v2, float normalX, float normalY, float normalZ,
                     int color, float r, float g, float b, float a) {
        quads.add(new SectionBlockData.BlockQuad(
                x1, y1, z1, x2, y2, z2,
                u1, v1, u2, v2,
                normalX, normalY, normalZ,
                color, r, g, b, a));
    }

    @Override
    public List<SectionBlockData.BlockQuad> harvest() {
        return List.copyOf(quads);
    }
}
