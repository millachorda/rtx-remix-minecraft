/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.screen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.Random;
import org.junit.jupiter.api.Test;

class LoadingScreenImageTest {
    @Test
    void theWindowIsCoveredWithoutStretchingThePicture() {
        assertArrayEquals(new int[] {0, 0, 1280, 720}, LoadingScreenImage.crop(1920, 1080));
        assertArrayEquals(new int[] {0, 90, 1280, 540}, LoadingScreenImage.crop(2560, 1080));
        assertArrayEquals(new int[] {280, 0, 720, 720}, LoadingScreenImage.crop(500, 500));
    }

    @Test
    void oneLoadKeepsItsPictureAndTheNextHasAnother() {
        Random random = new Random(7);
        long now = 1_000_000_000_000L;
        int first = LoadingScreenImage.choose(now, random);
        assertEquals(first, LoadingScreenImage.choose(now + 1_000_000_000L, random));
        assertEquals(first, LoadingScreenImage.choose(now + 3_500_000_000L, random));
        for (int i = 1; i < 50; i++) {
            int next = LoadingScreenImage.choose(now + i * 60_000_000_000L, random);
            assertNotEquals(first, next);
            first = next;
        }
    }

    @Test
    void everyPictureShipsAtTheSizeTheCropAssumes() throws IOException {
        for (int i = 0; i < LoadingScreenImage.COUNT; i++) {
            String path = "/assets/rtx-remix-renderer/textures/gui/loading/" + i + ".png";
            try (java.io.InputStream in = LoadingScreenImage.class.getResourceAsStream(path)) {
                assertNotNull(in, path);
                DataInputStream png = new DataInputStream(in);
                png.skipBytes(16);
                assertEquals(LoadingScreenImage.WIDTH, png.readInt(), path);
                assertEquals(LoadingScreenImage.HEIGHT, png.readInt(), path);
            }
        }
    }
}
