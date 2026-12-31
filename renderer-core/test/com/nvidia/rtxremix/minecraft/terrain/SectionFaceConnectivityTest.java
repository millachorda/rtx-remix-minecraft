/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static com.nvidia.rtxremix.minecraft.terrain.SectionFaceConnectivity.FACE_BOTTOM;
import static com.nvidia.rtxremix.minecraft.terrain.SectionFaceConnectivity.FACE_EAST;
import static com.nvidia.rtxremix.minecraft.terrain.SectionFaceConnectivity.FACE_NORTH;
import static com.nvidia.rtxremix.minecraft.terrain.SectionFaceConnectivity.FACE_SOUTH;
import static com.nvidia.rtxremix.minecraft.terrain.SectionFaceConnectivity.FACE_TOP;
import static com.nvidia.rtxremix.minecraft.terrain.SectionFaceConnectivity.FACE_WEST;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class SectionFaceConnectivityTest {

    private final SectionFaceConnectivity connectivity = new SectionFaceConnectivity();

    @Test
    void unknownAndEmptySectionsConnectEveryFace() {
        assertEquals(SectionFaceConnectivity.ALL, connectivity.compute(null));
        assertEquals(SectionFaceConnectivity.ALL, connectivity.compute(new long[64]));
    }

    @Test
    void solidSectionConnectsNothing() {
        assertEquals(SectionFaceConnectivity.NONE, connectivity.compute(solid()));
    }

    @Test
    void wallSplitsEastFromWest() {
        long[] opacity = new long[64];
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                set(opacity, 8, y, z);
            }
        }
        long relation = connectivity.compute(opacity);
        int fromWest = SectionFaceConnectivity.exits(relation, FACE_WEST);
        assertEquals(0, fromWest & (1 << FACE_EAST));
        // Each half still touches top, bottom, north and south.
        int expectedWest = (1 << FACE_WEST) | (1 << FACE_TOP) | (1 << FACE_BOTTOM)
                | (1 << FACE_NORTH) | (1 << FACE_SOUTH);
        assertEquals(expectedWest, fromWest);
    }

    @Test
    void sealedPocketTouchingOneFaceReachesOnlyThatFace() {
        long[] opacity = solid();
        // A shaft open at the top that stops before the bottom.
        for (int y = 4; y < 16; y++) clear(opacity, 5, y, 5);
        long relation = connectivity.compute(opacity);
        assertEquals(1 << FACE_TOP, SectionFaceConnectivity.exits(relation, FACE_TOP));
        assertEquals(0, SectionFaceConnectivity.exits(relation, FACE_BOTTOM));
    }

    @Test
    void interiorPocketAddsNothing() {
        long[] opacity = solid();
        clear(opacity, 7, 7, 7);
        clear(opacity, 8, 7, 7);
        assertEquals(SectionFaceConnectivity.NONE, connectivity.compute(opacity));
    }

    @Test
    void tunnelConnectsItsTwoEnds() {
        long[] opacity = solid();
        for (int x = 0; x < 16; x++) clear(opacity, x, 3, 3);
        long relation = connectivity.compute(opacity);
        assertEquals((1 << FACE_EAST) | (1 << FACE_WEST),
                SectionFaceConnectivity.exits(relation, FACE_WEST));
    }

    static long[] solid() {
        long[] opacity = new long[64];
        java.util.Arrays.fill(opacity, -1L);
        return opacity;
    }

    static void set(long[] opacity, int x, int y, int z) {
        int cell = (y << 8) | (z << 4) | x;
        opacity[cell >> 6] |= 1L << (cell & 63);
    }

    static void clear(long[] opacity, int x, int y, int z) {
        int cell = (y << 8) | (z << 4) | x;
        opacity[cell >> 6] &= ~(1L << (cell & 63));
    }
}
