/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * A 7x7-column world, sections 0..7: stone in 0..3, a surface section at 4
 * whose lower half is stone, air above. The camera stands on the surface of
 * column (0, 0) and culls within one chunk, with two-section bands.
 */
class TerrainOcclusionCullerTest {

    private static final int BOTTOM = 0;
    private static final int TOP = 8;
    private static int hash = 1;

    @Test
    void sealedUndergroundIsCulledOnlyOnTheSecondSweep() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);

        culler.update(System.nanoTime());
        assertFalse(culler.isSectionCulled(1, 1, 0),
                "One sweep only marks a band eligible");

        culler.update(System.nanoTime());
        assertTrue(culler.isSectionCulled(1, 1, 0));
        assertTrue(culler.isSectionCulled(0, 0, 0));
        assertFalse(culler.isSectionCulled(0, 4, 0), "Sky-exposed surface stays");
        assertFalse(culler.isSectionCulled(1, 2, 0), "The camera guard keeps the band below it");
        assertFalse(culler.isSectionCulled(3, 1, 0), "Columns beyond the cull radius stay");
        // Nine columns inside the radius, two sections each in band 0.
        assertEquals(18, culler.culledSectionCount());
        assertTrue(culler.changedColumnCount() > 0);
    }

    /** Flat ground that fills its section up to the boundary has no opening, yet its top is on screen. */
    @Test
    void solidGroundEndingOnASectionBoundaryStays() {
        TerrainState terrain = new TerrainState(128);
        for (int cx = -5; cx <= 5; cx++) {
            for (int cz = -5; cz <= 5; cz++) {
                for (int sy = 0; sy < 4; sy++) {
                    terrain.addSection(cx, sy, cz, hash++, "stone", 0, 0, 0, 0, 0, 0,
                            SectionFaceConnectivityTest.solid());
                }
            }
        }
        TerrainOcclusionCuller culler = sparseCuller(terrain, (cx, sy, cz) -> sy >= 4);
        culler.configure(true, 3, BOTTOM, TOP);
        for (int i = 0; i < 4; i++) culler.update(System.nanoTime());

        assertFalse(culler.isSectionCulled(3, 3, 0), "Ground under open sky");
        assertTrue(culler.isSectionCulled(3, 1, 0), "Stone below it is still enclosed");
    }

    /** Under a roof only the flood, not the sky, can tell that a solid floor is on screen. */
    @Test
    void solidWallsOfAReachedCaveStay() {
        TerrainState terrain = new TerrainState(128);
        for (int cx = -5; cx <= 5; cx++) {
            for (int cz = -5; cz <= 5; cz++) {
                for (int sy = 0; sy < 7; sy++) {
                    if (sy == 4) continue;
                    terrain.addSection(cx, sy, cz, hash++, "stone", 0, 0, 0, 0, 0, 0,
                            SectionFaceConnectivityTest.solid());
                }
                open(terrain, cx, 4, cz);
            }
        }
        TerrainOcclusionCuller culler = sparseCuller(terrain, (cx, sy, cz) -> sy >= 7);
        culler.configure(true, 3, BOTTOM, TOP);
        for (int i = 0; i < 4; i++) culler.update(System.nanoTime());

        assertFalse(culler.isSectionCulled(3, 3, 0), "The cave's floor");
        assertTrue(culler.isSectionCulled(3, 1, 0), "Stone below it is still enclosed");
    }

    @Test
    void steadyStateDoesNotChurn() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        culler.clearChanges();
        for (int i = 0; i < 10; i++) {
            culler.setPlayer(8 + (i & 1), 72, 8);
            culler.update(System.nanoTime());
        }
        assertEquals(0, culler.changedColumnCount());
        assertTrue(culler.isSectionCulled(1, 1, 0));
    }

    @Test
    void diggingIntoACaveRevealsItTheSameFrame() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        culler.clearChanges();
        assertTrue(culler.isSectionCulled(1, 1, 0));

        // The cave's ceiling opens; nothing visible touches it yet.
        open(terrain, 1, 1, 0);
        culler.onSectionChanged(1, 1, 0);
        assertTrue(culler.isSectionCulled(1, 1, 0));

        // The stone between the surface and the cave is dug out.
        open(terrain, 1, 2, 0);
        culler.onSectionChanged(1, 2, 0);

        assertFalse(culler.isSectionCulled(1, 1, 0));
        assertFalse(culler.isSectionCulled(1, 0, 0), "The whole band comes back");
        assertFalse(culler.isSectionCulled(0, 1, 0), "The cave's solid wall is on screen");
        assertTrue(culler.isSectionCulled(-1, 1, 0), "Still-sealed neighbours stay culled");
        assertTrue(culler.changedColumnCount() > 0);
    }

    @Test
    void activityInsideASealedCaveDoesNotRevealIt() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        culler.clearChanges();
        assertTrue(culler.isSectionCulled(0, 1, 1), "precondition");

        open(terrain, 0, 1, 1);
        culler.onSectionChanged(0, 1, 1);

        assertTrue(culler.isSectionCulled(0, 1, 1));
        assertEquals(0, culler.changedColumnCount());
    }

    @Test
    void teleportingIntoACulledBandRevealsItImmediately() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        assertTrue(culler.isSectionCulled(-1, 0, 0));

        culler.setPlayer(-8, 8, 8);

        assertFalse(culler.isSectionCulled(-1, 0, 0));
        assertFalse(culler.isSectionCulled(0, 1, 0), "Guard columns around the camera come back");
    }

    @Test
    void revealedBandIsNotReculledFromAFloodThatPredatesIt() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        culler.setPlayer(-8, 8, 8);
        culler.setPlayer(8, 72, 8);
        assertFalse(culler.isSectionCulled(-1, 0, 0));

        // The next update runs a fresh flood; the band needs two sweeps from it.
        culler.update(System.nanoTime());
        assertFalse(culler.isSectionCulled(-1, 0, 0));
        culler.update(System.nanoTime());
        assertTrue(culler.isSectionCulled(-1, 0, 0));
    }

    @Test
    void disablingRevealsEverything() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = culler(terrain);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        culler.clearChanges();

        culler.configure(false, 1, BOTTOM, TOP);

        assertFalse(culler.isSectionCulled(1, 1, 0));
        assertEquals(0, culler.culledSectionCount());
        assertEquals(9, culler.changedColumnCount());
    }

    @Test
    void cameraInsideAnOpaqueBlockCullsNothing() {
        TerrainState terrain = world();
        TerrainOcclusionCuller culler = new TerrainOcclusionCuller(
                terrain, Long.MAX_VALUE / 4, 0L, Long.MAX_VALUE / 4);
        culler.configure(true, 1, BOTTOM, TOP);
        culler.setPlayer(8, 66, 8); // stone half of the surface section
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        assertEquals(0, culler.culledSectionCount());
    }

    /**
     * Vanilla compiles only sections its own walk reaches, so most stone is
     * never captured. A cave whose capture opens onto uncaptured stone must
     * not count as reachable through it; a cave joined to the surface by a
     * captured shaft must stay.
     */
    @Test
    void uncapturedStoneDoesNotCarryTheFlood() {
        TerrainOcclusionCuller fixed = sparseCuller(sparseWorld(), (cx, sy, cz) -> sy >= 5);
        fixed.update(System.nanoTime());
        fixed.update(System.nanoTime());
        assertTrue(fixed.isSectionCulled(1, 1, 0), "Sealed cave behind uncaptured stone is culled");
        assertFalse(fixed.isSectionCulled(-1, 1, 0), "Cave under the shaft stays");
        assertFalse(fixed.isSectionCulled(-1, 2, 0), "The shaft stays");
        assertFalse(fixed.isSectionCulled(1, 4, 0), "Surface stays");
        // 49 surface sections, three air sections above each, the shaft and its cave;
        // none of the uncaptured stone.
        assertEquals(49 + 49 * 3 + 3, fixed.reachableSectionCount());

        // Treating every uncaptured section as air is the bug: the cave's
        // opening into uncaptured stone floods the whole underground.
        TerrainOcclusionCuller leaky = sparseCuller(sparseWorld(), (cx, sy, cz) -> true);
        leaky.update(System.nanoTime());
        leaky.update(System.nanoTime());
        assertFalse(leaky.isSectionCulled(1, 1, 0));
        assertEquals(0, leaky.culledSectionCount());
    }

    @Test
    void sealedCaveIsRevealedWhenItsStoneIsCapturedOpen() {
        TerrainState terrain = sparseWorld();
        TerrainOcclusionCuller culler = sparseCuller(terrain, (cx, sy, cz) -> sy >= 5);
        culler.update(System.nanoTime());
        culler.update(System.nanoTime());
        assertTrue(culler.isSectionCulled(1, 1, 0), "precondition");

        // The stone east of the cave arrives as an open capture that opens onto it.
        terrain.addSection(2, 1, 0, hash++, "tunnel", -1L, -1L, -1L, -1L, -1L, -1L, new long[64]);
        culler.onSectionChanged(2, 1, 0);
        assertFalse(culler.isSectionCulled(1, 1, 0));
    }

    private static TerrainOcclusionCuller sparseCuller(TerrainState terrain,
                                                       TerrainOcclusionCuller.SectionAirQuery air) {
        TerrainOcclusionCuller culler = new TerrainOcclusionCuller(
                terrain, Long.MAX_VALUE / 4, 0L, Long.MAX_VALUE / 4);
        culler.setAirQuery(air);
        culler.configure(true, 1, BOTTOM, TOP);
        culler.setPlayer(8, 72, 8);
        return culler;
    }

    /**
     * Only what vanilla would have compiled is captured: the surface of every
     * column, a shaft at column (-1, 0) down to a cave at section 1 whose
     * tunnel runs west into uncaptured stone, and a cave at (1, 1, 0) whose
     * east side opens into uncaptured stone. Sections 0..3 elsewhere are stone
     * with no capture; 5 and up are air.
     */
    private static TerrainState sparseWorld() {
        TerrainState terrain = new TerrainState(128);
        long[] surface = new long[64];
        for (int i = 0; i < 32; i++) surface[i] = -1L; // rows 0..7 opaque
        for (int cx = -3; cx <= 3; cx++) {
            for (int cz = -3; cz <= 3; cz++) {
                if (cx == -1 && cz == 0) continue;
                terrain.addSection(cx, 4, cz, hash++, "surface", -1L, 0L, -1L, -1L, -1L, -1L,
                        surface.clone());
            }
        }
        long hole = 1L << (3 * 8 + 3); // the 2x2 cell at x 6..7, z 6..7
        long[] shaftTop = surface.clone();
        for (int y = 0; y < 8; y++) shaftHole(shaftTop, y);
        terrain.addSection(-1, 4, 0, hash++, "shaft-top", -1L, hole, -1L, -1L, -1L, -1L, shaftTop);
        for (int sy = 2; sy <= 3; sy++) {
            long[] shaft = SectionFaceConnectivityTest.solid();
            for (int y = 0; y < 16; y++) shaftHole(shaft, y);
            terrain.addSection(-1, sy, 0, hash++, "shaft", hole, hole, 0, 0, 0, 0, shaft);
        }
        long[] cave = SectionFaceConnectivityTest.solid();
        for (int y = 8; y < 16; y++) shaftHole(cave, y);
        for (int x = 0; x < 8; x++) {
            for (int z = 6; z < 8; z++) SectionFaceConnectivityTest.clear(cave, x, 8, z);
        }
        terrain.addSection(-1, 1, 0, hash++, "cave", hole, 0, 0, 1L << (4 * 8 + 3), 0, 0, cave);

        long[] sealed = SectionFaceConnectivityTest.solid();
        for (int x = 7; x < 16; x++) SectionFaceConnectivityTest.clear(sealed, x, 7, 7);
        terrain.addSection(1, 1, 0, hash++, "sealed", 0, 0, 1L << (3 * 8 + 3), 0, 0, 0, sealed);
        return terrain;
    }

    private static void shaftHole(long[] opacity, int y) {
        for (int x = 6; x < 8; x++) {
            for (int z = 6; z < 8; z++) SectionFaceConnectivityTest.clear(opacity, x, y, z);
        }
    }

    private static TerrainOcclusionCuller culler(TerrainState terrain) {
        TerrainOcclusionCuller culler = new TerrainOcclusionCuller(
                terrain, Long.MAX_VALUE / 4, 0L, Long.MAX_VALUE / 4);
        culler.configure(true, 1, BOTTOM, TOP);
        culler.setPlayer(8, 72, 8);
        return culler;
    }

    private static TerrainState world() {
        TerrainState terrain = new TerrainState(128);
        long[] surface = new long[64];
        for (int i = 0; i < 32; i++) surface[i] = -1L; // rows 0..7 opaque
        for (int cx = -3; cx <= 3; cx++) {
            for (int cz = -3; cz <= 3; cz++) {
                for (int sy = 0; sy < 4; sy++) {
                    terrain.addSection(cx, sy, cz, hash++, "stone", 0, 0, 0, 0, 0, 0,
                            SectionFaceConnectivityTest.solid());
                }
                terrain.addSection(cx, 4, cz, hash++, "surface", -1L, 0L, -1L, -1L, -1L, -1L,
                        surface.clone());
            }
        }
        // A sealed cave pocket.
        long[] pocket = SectionFaceConnectivityTest.solid();
        SectionFaceConnectivityTest.clear(pocket, 7, 7, 7);
        terrain.addSection(1, 1, 0, hash++, "cave", 0, 0, 0, 0, 0, 0, pocket);
        return terrain;
    }

    /** Replaces a section with open air on every face. */
    private static void open(TerrainState terrain, int cx, int sy, int cz) {
        terrain.addSection(cx, sy, cz, hash++, "open", -1L, -1L, -1L, -1L, -1L, -1L, new long[64]);
    }
}
