/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sky;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlPackLayoutTest {

    private static final int HALF_RGBA_BYTES = 4 * Short.BYTES;
    private static final int FLOAT_RGBA_BYTES = 4 * Float.BYTES;

    @Test
    void skyReadbackFillsItsBufferExactlyUnderTheAppliedLayout() {
        assertEquals(
                AtmosphericSkyGenerator.READBACK_BYTES,
                GlPackLayout.requiredBytes(
                        AtmosphericSkyGenerator.WIDTH,
                        AtmosphericSkyGenerator.HEIGHT + 1,
                        HALF_RGBA_BYTES,
                        Short.BYTES));
    }

    @Test
    void transmittanceLutReadbackMatchesItsDestinationSize() {
        assertEquals(
                (long) AtmosphericSkyGenerator.LUT_WIDTH
                        * AtmosphericSkyGenerator.LUT_HEIGHT * FLOAT_RGBA_BYTES,
                GlPackLayout.requiredBytes(
                        AtmosphericSkyGenerator.LUT_WIDTH,
                        AtmosphericSkyGenerator.LUT_HEIGHT,
                        FLOAT_RGBA_BYTES,
                        Float.BYTES));
    }

    /**
     * The 26.1.2 backend leaves the row length of its last texture-to-buffer copy, such
     * as a 3840-wide screenshot. Under that state the sky pack overruns its buffer,
     * which GL rejects, so the generator must reset the layout before reading back.
     */
    @Test
    void rowLengthLeftByAScreenshotOverrunsTheSkyReadbackBuffer() {
        long required = GlPackLayout.requiredBytes(
                AtmosphericSkyGenerator.WIDTH,
                AtmosphericSkyGenerator.HEIGHT + 1,
                HALF_RGBA_BYTES,
                Short.BYTES,
                3840,
                0,
                0,
                1);
        assertTrue(required > AtmosphericSkyGenerator.READBACK_BYTES);
    }

    @Test
    void alignmentPadsRowsOnlyWhenWiderThanAComponent() {
        // 3 one-byte RGB pixels per row: 9 bytes, padded to 12 at alignment 4.
        assertEquals(12L + 9L, GlPackLayout.requiredBytes(3, 2, 3, 1, 0, 0, 0, 4));
        // Components at least as wide as the alignment never pad.
        assertEquals(2L * 3 * 16, GlPackLayout.requiredBytes(3, 2, 16, 4, 0, 0, 0, 4));
    }

    @Test
    void skipsOffsetTheFirstPackedPixel() {
        assertEquals(
                2L * 40 + 3L * 8 + 40,
                GlPackLayout.requiredBytes(5, 1, 8, 2, 0, 3, 2, 4));
    }
}
