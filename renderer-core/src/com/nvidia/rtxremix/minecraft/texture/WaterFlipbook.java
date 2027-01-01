/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import java.nio.ByteBuffer;
import java.util.stream.IntStream;

/** Adds in-between frames to the looping water-normal flipbook, so ripples move smoothly at high frame rates. */
final class WaterFlipbook {
    private WaterFlipbook() {
    }

    /**
     * Fills {@code out} with {@code factor} times the frames of {@code in}, both RG8 sheets of square
     * frames laid out row by row. Every {@code factor}-th frame is an original; the others follow a
     * Catmull-Rom curve through the four nearest originals, wrapping from the last frame to the first.
     */
    static void interpolate(ByteBuffer in, int inColumns, int inRows,
            ByteBuffer out, int outColumns, int outRows, int frameSize, int factor) {
        int frames = inColumns * inRows;
        if (factor < 1 || outColumns * outRows != frames * factor) {
            throw new IllegalArgumentException("The sheets do not hold matching frame counts");
        }
        int rowBytes = frameSize * 2;
        IntStream.range(0, frames * factor).parallel().forEach(frame -> {
            int source = frame / factor;
            float t = (frame % factor) / (float) factor;
            float[] weights = {
                ((-0.5f * t + 1f) * t - 0.5f) * t,
                (1.5f * t - 2.5f) * t * t + 1f,
                ((-1.5f * t + 2f) * t + 0.5f) * t,
                (0.5f * t - 0.5f) * t * t
            };
            byte[] row = new byte[rowBytes];
            float[] sum = new float[rowBytes];
            for (int y = 0; y < frameSize; y++) {
                java.util.Arrays.fill(sum, 0.5f);
                for (int k = 0; k < 4; k++) {
                    if (weights[k] == 0f) {
                        continue;
                    }
                    in.get(offset(Math.floorMod(source + k - 1, frames), inColumns, frameSize, y), row);
                    for (int x = 0; x < rowBytes; x++) {
                        sum[x] += weights[k] * (row[x] & 0xFF);
                    }
                }
                for (int x = 0; x < rowBytes; x++) {
                    row[x] = (byte) Math.max(0, Math.min(255, (int) sum[x]));
                }
                out.put(offset(frame, outColumns, frameSize, y), row);
            }
        });
    }

    private static int offset(int frame, int columns, int frameSize, int y) {
        return ((frame / columns * frameSize + y) * columns + frame % columns) * frameSize * 2;
    }
}
