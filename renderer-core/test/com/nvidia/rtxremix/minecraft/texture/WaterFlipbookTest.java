/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

class WaterFlipbookTest {
    private static final int SIZE = 2;

    /** One wave over the whole loop, in every channel of every texel. */
    private static double wave(double turn) {
        return 128 + 100 * Math.sin(2 * Math.PI * turn);
    }

    private static int at(ByteBuffer sheet, int columns, int frame, int x, int y) {
        return sheet.get((((frame / columns) * SIZE + y) * columns + frame % columns) * SIZE * 2 + x) & 0xFF;
    }

    @Test
    void inBetweenFramesFollowTheWaveAndTheLoopCloses() {
        ByteBuffer in = ByteBuffer.allocateDirect(12 * SIZE * SIZE * 2);
        for (int frame = 0; frame < 12; frame++) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE * 2; x++) {
                    in.put((((frame / 4) * SIZE + y) * 4 + frame % 4) * SIZE * 2 + x, (byte) Math.round(wave(frame / 12.0)));
                }
            }
        }
        ByteBuffer out = ByteBuffer.allocateDirect(36 * SIZE * SIZE * 2);
        WaterFlipbook.interpolate(in, 4, 3, out, 6, 6, SIZE, 3);
        for (int frame = 0; frame < 36; frame++) {
            for (int y = 0; y < SIZE; y++) {
                for (int x = 0; x < SIZE * 2; x++) {
                    assertEquals(wave(frame / 36.0), at(out, 6, frame, x, y), 3, "frame " + frame);
                    if (frame % 3 == 0) {
                        assertEquals(at(in, 4, frame / 3, x, y), at(out, 6, frame, x, y));
                    }
                }
            }
        }
    }

    @Test
    void refusesSheetsThatDoNotMatch() {
        ByteBuffer any = ByteBuffer.allocateDirect(64);
        assertThrows(IllegalArgumentException.class, () -> WaterFlipbook.interpolate(any, 2, 2, any, 3, 3, 1, 3));
    }
}
