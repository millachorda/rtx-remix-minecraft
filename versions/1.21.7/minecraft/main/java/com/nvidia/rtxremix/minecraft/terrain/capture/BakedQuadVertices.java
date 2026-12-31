/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.util.ARGB;

/** Reads a baked quad's packed vertices: position, ABGR colour, UV, light and packed normal, eight ints each. */
public final class BakedQuadVertices {
    private static final int STRIDE = 8;

    private BakedQuadVertices() {}

    public static float x(BakedQuad quad, int vertex) { return read(quad, vertex, 0); }
    public static float y(BakedQuad quad, int vertex) { return read(quad, vertex, 1); }
    public static float z(BakedQuad quad, int vertex) { return read(quad, vertex, 2); }
    public static float u(BakedQuad quad, int vertex) { return read(quad, vertex, 4); }
    public static float v(BakedQuad quad, int vertex) { return read(quad, vertex, 5); }

    /** The baked ARGB colour: opaque white for every vanilla quad. */
    public static int color(BakedQuad quad, int vertex) {
        return ARGB.fromABGR(quad.vertices()[vertex * STRIDE + 3]);
    }

    /** Signed normalized bytes, x in the lowest; zero when the quad carries no normal. */
    public static int normal(BakedQuad quad, int vertex) {
        return quad.vertices()[vertex * STRIDE + 7];
    }

    private static float read(BakedQuad quad, int vertex, int element) {
        return Float.intBitsToFloat(quad.vertices()[vertex * STRIDE + element]);
    }
}
