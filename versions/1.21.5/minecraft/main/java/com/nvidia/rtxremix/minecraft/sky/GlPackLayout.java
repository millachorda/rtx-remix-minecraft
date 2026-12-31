/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sky;

/**
 * The OpenGL pixel-pack layout the sky readbacks use, and the byte count a pack
 * into a buffer object needs under any layout.
 *
 * <p>Pack state is global context state. Minecraft 1.21.5's graphics backend sets
 * {@code GL_PACK_ROW_LENGTH} to the source width for every texture-to-buffer copy
 * (a screenshot, for one) and never restores it. A later {@code glGetTexImage}
 * into a pixel-pack buffer then needs rows that long: for the 256-wide sky that is
 * far past the readback buffer, so GL rejects the pack with
 * {@code GL_INVALID_OPERATION} and the buffer keeps whatever an earlier readback
 * left in it. The sky therefore re-applies this layout before each readback.
 */
final class GlPackLayout {

    /** Rows as long as the image being packed. */
    static final int ROW_LENGTH = 0;
    static final int SKIP_PIXELS = 0;
    static final int SKIP_ROWS = 0;
    /** GL's default; every sky row is a multiple of eight bytes anyway. */
    static final int ALIGNMENT = 4;

    private GlPackLayout() {}

    /**
     * Bytes GL addresses when packing a {@code width x height} image with the given
     * pack state, measured from the buffer offset; a pack is valid only when the
     * buffer holds at least this many bytes past that offset.
     *
     * @param pixelBytes bytes in one pixel group
     * @param componentBytes bytes in one component, which decides whether the
     *     alignment pads rows
     * @param rowLength {@code GL_PACK_ROW_LENGTH}; 0 means {@code width}
     */
    static long requiredBytes(
            int width,
            int height,
            int pixelBytes,
            int componentBytes,
            int rowLength,
            int skipPixels,
            int skipRows,
            int alignment) {
        if (width <= 0 || height <= 0) {
            return 0L;
        }
        long rowPixels = rowLength > 0 ? rowLength : width;
        long rowBytes = rowPixels * pixelBytes;
        long stride = componentBytes >= alignment
                ? rowBytes
                : (rowBytes + alignment - 1) / alignment * alignment;
        return (long) skipRows * stride
                + (long) skipPixels * pixelBytes
                + (long) (height - 1) * stride
                + (long) width * pixelBytes;
    }

    /** {@link #requiredBytes} under the layout the sky readbacks apply. */
    static long requiredBytes(int width, int height, int pixelBytes, int componentBytes) {
        return requiredBytes(
                width, height, pixelBytes, componentBytes,
                ROW_LENGTH, SKIP_PIXELS, SKIP_ROWS, ALIGNMENT);
    }
}
