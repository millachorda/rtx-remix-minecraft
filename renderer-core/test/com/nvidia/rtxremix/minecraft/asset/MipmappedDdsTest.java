/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TexturePurpose;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MipmappedDdsTest {
    private static ByteBuffer encode(int width, int height, int format, int purpose, int... bytes) {
        ByteBuffer pixels = ByteBuffer.allocateDirect(bytes.length);
        for (int value : bytes) {
            pixels.put((byte) value);
        }
        pixels.flip();
        ByteBuffer file = ByteBuffer.allocateDirect(MipmappedDds.fileBytes(width, height, format, purpose) + 7);
        MipmappedDds.encode(pixels, width, height, format, purpose, file);
        assertEquals(0, pixels.position());
        return file;
    }

    private static int at(ByteBuffer file, int offset) {
        return file.get(MipmappedDds.HEADER_BYTES + offset) & 0xFF;
    }

    @Test
    void headerDescribesEveryLevel() {
        ByteBuffer file = encode(4, 2, TextureFormat.R8_UNORM, TexturePurpose.DATA, 0, 0, 0, 0, 0, 0, 0, 0);
        assertEquals(148 + 8 + 2 + 1, file.remaining());
        assertEquals(0x20534444, file.getInt(0));
        assertEquals(2, file.getInt(12));
        assertEquals(4, file.getInt(16));
        assertEquals(3, file.getInt(28));
        assertEquals(61, file.getInt(128));
    }

    @Test
    void dataLevelsAverageAndHeightLevelsKeepTheMaximum() {
        int[] texels = {10, 20, 100, 100, 30, 41, 100, 104};
        ByteBuffer mean = encode(4, 2, TextureFormat.R8_UNORM, TexturePurpose.DATA, texels);
        assertEquals(25, at(mean, 8));
        assertEquals(101, at(mean, 9));
        assertEquals(63, at(mean, 10));
        ByteBuffer maximum = encode(4, 2, TextureFormat.R8_UNORM, TexturePurpose.HEIGHTMAP, texels);
        assertEquals(41, at(maximum, 8));
        assertEquals(104, at(maximum, 9));
        assertEquals(104, at(maximum, 10));
    }

    @Test
    void colourChannelsStayApartAndOddSizesEndAtOneTexel() {
        ByteBuffer file = encode(3, 1, TextureFormat.RGBA8_UNORM, TexturePurpose.COLOR,
                0, 40, 80, 255, 20, 60, 100, 255, 250, 250, 250, 250);
        assertEquals(148 + 12 + 4, file.remaining());
        assertEquals(10, at(file, 12));
        assertEquals(50, at(file, 13));
        assertEquals(90, at(file, 14));
        assertEquals(255, at(file, 15));
    }

    @Test
    void tangentNormalsBecomeTwoChannels() {
        ByteBuffer flat = encode(2, 1, TextureFormat.RGBA8_UNORM, TexturePurpose.NORMAL_DX,
                128, 128, 255, 255, 128, 128, 255, 255);
        assertEquals(148 + 4 + 2, flat.remaining());
        assertEquals(49, flat.getInt(128));
        for (int i = 0; i < 6; i++) {
            assertEquals(128, at(flat, i));
        }
        // The two conventions differ only in the sign of green.
        assertEquals(MipmappedDds.octahedral(200, 60, 220),
                encode(1, 1, TextureFormat.RGBA8_UNORM, TexturePurpose.NORMAL_DX, 200, 195, 220, 255)
                        .getShort(148) & 0xFFFF);
    }

    /** The runtime reads x + y and x - y: a normal leaning only along x fills both channels alike. */
    @Test
    void normalsAreWrittenTurnedAsTheRuntimeReadsThem() {
        int alongX = MipmappedDds.octahedral(228, 128, 228);
        assertEquals(191, alongX & 0xFF);
        assertEquals(191, alongX >> 8);
        int alongY = MipmappedDds.octahedral(128, 228, 228);
        assertEquals(191, alongY & 0xFF);
        assertEquals(64, alongY >> 8);
    }

    @Test
    void onlyEightBitFormatsAreTaken() {
        assertTrue(MipmappedDds.supports(TextureFormat.RG8_UNORM, TexturePurpose.NORMAL_OTH));
        assertFalse(MipmappedDds.supports(TextureFormat.RG8_UNORM, TexturePurpose.NORMAL_DX));
        assertFalse(MipmappedDds.supports(TextureFormat.RGBA16_SFLOAT, TexturePurpose.COLOR));
    }

    @Test
    void theGpuDecidesUnlessThePropertyDoes() {
        assertTrue(MipmappedTextureFiles.wanted(null, true));
        assertFalse(MipmappedTextureFiles.wanted(" ", false));
        assertTrue(MipmappedTextureFiles.wanted("true", false));
        assertFalse(MipmappedTextureFiles.wanted("false", true));
    }
}
