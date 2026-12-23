/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sky;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Holds the star positions Minecraft's canonical star-field builder last
 * produced. {@code SkyRendererMixin} records them as vanilla uploads the star
 * buffer; the field depends on nothing but a fixed seed, so the last capture
 * stays valid for every later sky renderer.
 *
 * <p>Render thread only, like the sky renderer that fills it.
 */
public final class MinecraftStarField {
    private static float[] positions;

    private MinecraftStarField() {}

    /**
     * Records the packed vertex stream of the star buffer.
     *
     * @param vertices the vertex bytes, read from its position to its limit and
     *     left untouched
     * @param stride bytes per vertex
     * @param positionOffset byte offset of the XYZ float position in a vertex
     */
    public static void record(ByteBuffer vertices, int stride, int positionOffset) {
        ByteBuffer source = vertices.duplicate().order(ByteOrder.nativeOrder());
        int base = source.position();
        int vertexCount = source.remaining() / stride;
        float[] captured = new float[vertexCount * 3];
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            int offset = base + vertex * stride + positionOffset;
            int destination = vertex * 3;
            captured[destination] = source.getFloat(offset);
            captured[destination + 1] = source.getFloat(offset + Float.BYTES);
            captured[destination + 2] = source.getFloat(offset + 2 * Float.BYTES);
        }
        positions = captured;
    }

    /** Forgets the recorded field, for a session in which RTX Remix is disabled. */
    public static void clear() {
        positions = null;
    }

    /**
     * Returns a copy of the packed XYZ star vertices in Minecraft's star-field
     * object space, or null when vanilla has not built the field yet.
     */
    public static float[] copy() {
        float[] captured = positions;
        return captured == null ? null : captured.clone();
    }
}
