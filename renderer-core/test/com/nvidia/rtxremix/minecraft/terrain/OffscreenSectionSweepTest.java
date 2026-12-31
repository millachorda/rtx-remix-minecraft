/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OffscreenSectionSweepTest {

    @Test
    void compilesOnlyDirtyLoadedLitSections() {
        assertFalse(OffscreenSectionSweep.wantsCompile(false, true, false, true, true), "Clean section");
        assertFalse(OffscreenSectionSweep.wantsCompile(true, false, false, true, true), "Unloaded or unlit chunk");
        assertTrue(OffscreenSectionSweep.wantsCompile(true, true, false, true, false),
                "A compiled section rebuilds without the neighbour gate, as vanilla's does");
    }

    @Test
    void firstBuildNeedsBlocksAndNeighbours() {
        assertTrue(OffscreenSectionSweep.wantsCompile(true, true, false, false, true));
        assertFalse(OffscreenSectionSweep.wantsCompile(true, true, false, false, false),
                "A first build waits for its neighbour columns");
        assertFalse(OffscreenSectionSweep.wantsCompile(true, true, true, false, true),
                "An all-air section is never first-built");
    }

    @Test
    void compiledSectionThatEmptiedIsRebuiltSoItsCaptureIsReplaced() {
        assertTrue(OffscreenSectionSweep.wantsCompile(true, true, true, true, false));
    }

    @Test
    void admissionsFillTheQueueOnlyUpToItsCap() {
        assertEquals(4, OffscreenSectionSweep.admissions(0, 16, 4));
        assertEquals(3, OffscreenSectionSweep.admissions(13, 16, 4));
        assertEquals(0, OffscreenSectionSweep.admissions(16, 16, 4), "Vanilla's own work fills the queue");
        assertEquals(0, OffscreenSectionSweep.admissions(40, 16, 4));
        assertEquals(0, OffscreenSectionSweep.admissions(-1, 16, 4), "No dispatcher");
    }

    @Test
    void radiusIsFullDetailPlusHysteresisAndNeverPastTheRenderDistance() {
        assertEquals(13, OffscreenSectionSweep.sweepRadius(true, 12, 32));
        assertEquals(12, OffscreenSectionSweep.sweepRadius(true, 12, 12));
        assertEquals(16, OffscreenSectionSweep.sweepRadius(false, 12, 16), "Without a far zone all is full detail");
        assertEquals(16, OffscreenSectionSweep.sweepRadius(false, Integer.MAX_VALUE, 16));
    }

    @Test
    void verticalOrderWalksOutwardFromTheCamera() {
        int[] expected = {0, 1, -1, 2, -2, 3, -3};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], OffscreenSectionSweep.verticalOffset(i));
        }
    }

    @Test
    void columnsAreNearestFirstAndCoverTheBoxOnce() {
        int radius = 3;
        int[] order = OffscreenSectionSweep.columnOrder(radius);
        assertEquals(49, order.length);
        assertEquals(0, OffscreenSectionSweep.unpackX(order[0]));
        assertEquals(0, OffscreenSectionSweep.unpackZ(order[0]));
        Set<Long> seen = new HashSet<>();
        long previous = -1;
        for (int packed : order) {
            int dx = OffscreenSectionSweep.unpackX(packed);
            int dz = OffscreenSectionSweep.unpackZ(packed);
            assertTrue(Math.abs(dx) <= radius && Math.abs(dz) <= radius);
            long distance = (long) dx * dx + (long) dz * dz;
            assertTrue(distance >= previous, "Nearest first");
            previous = distance;
            assertTrue(seen.add(((long) dx << 32) ^ (dz & 0xFFFFFFFFL)), "Each column once");
        }
    }

    @Test
    void oneSweepVisitsEveryInWorldSectionOnce() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(2, -4, 24);
        sweep.recenter(100, 5, -7);
        Set<String> visited = new HashSet<>();
        int inWorld = 0;
        for (int i = 0; i < sweep.length(); i++) {
            if (!sweep.advance()) {
                continue;
            }
            inWorld++;
            assertTrue(sweep.y() >= -4 && sweep.y() < 20);
            assertTrue(Math.abs(sweep.x() - 100) <= 2 && Math.abs(sweep.z() + 7) <= 2);
            assertTrue(visited.add(sweep.x() + "," + sweep.y() + "," + sweep.z()));
        }
        assertEquals(25 * 24, inWorld);
        // The first position of the next sweep is the camera's own section.
        assertTrue(sweep.advance());
        assertEquals(100, sweep.x());
        assertEquals(5, sweep.y());
        assertEquals(-7, sweep.z());
    }

    @Test
    void cameraAboveTheWorldStillReachesTheBottomSection() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(0, -4, 24);
        sweep.recenter(0, 40, 0);
        boolean sawBottom = false;
        int inWorld = 0;
        for (int i = 0; i < sweep.length(); i++) {
            if (sweep.advance()) {
                inWorld++;
                sawBottom |= sweep.y() == -4;
            }
        }
        assertEquals(24, inWorld);
        assertTrue(sawBottom);
    }

    @Test
    void movingToAnotherSectionRestartsNearestFirst() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(4, 0, 16);
        sweep.recenter(0, 8, 0);
        for (int i = 0; i < 50; i++) {
            sweep.advance();
        }
        sweep.recenter(0, 8, 0);
        while (!sweep.advance()) {
            // skip out-of-world steps
        }
        assertFalse(sweep.x() == 0 && sweep.y() == 8 && sweep.z() == 0, "Same section keeps its place");

        sweep.recenter(1, 8, 0);
        assertTrue(sweep.advance());
        assertEquals(1, sweep.x());
        assertEquals(8, sweep.y());
        assertEquals(0, sweep.z());
    }

    @Test
    void notCenteredOrEmptySweepVisitsNothing() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(2, 0, 16);
        assertFalse(sweep.advance(), "No camera yet");
        sweep.configure(2, 0, 0);
        sweep.recenter(0, 0, 0);
        assertEquals(0, sweep.length());
        assertFalse(sweep.advance());
    }

    @Test
    void nearRadiusIsChebyshevOnEveryAxis() {
        assertTrue(OffscreenSectionSweep.isNear(0, 0, 0, 2));
        assertTrue(OffscreenSectionSweep.isNear(2, -2, 2, 2));
        assertFalse(OffscreenSectionSweep.isNear(3, 0, 0, 2));
        assertFalse(OffscreenSectionSweep.isNear(0, -3, 0, 2), "A cave three sections down is not near");
        assertFalse(OffscreenSectionSweep.isNear(0, 0, 3, 2));
        assertTrue(OffscreenSectionSweep.isNear(0, 0, 0, 0));
        assertFalse(OffscreenSectionSweep.isNear(1, 0, 0, 0));
    }

    @Test
    void bandStartsOneSectionBelowTheLowestSurfaceSection() {
        assertEquals(3, OffscreenSectionSweep.bandBottomSection(64, 1), "Surface y=64 sits in section 4");
        assertEquals(2, OffscreenSectionSweep.bandBottomSection(63, 1), "y=63 sits in section 3");
        assertEquals(-6, OffscreenSectionSweep.bandBottomSection(-65, 1), "y=-65 sits in section -5: negative Y floors");
        assertEquals(4, OffscreenSectionSweep.bandBottomSection(64, 0));
        assertEquals(Integer.MIN_VALUE, OffscreenSectionSweep.bandBottomSection(OffscreenSectionSweep.NO_SURFACE, 1),
                "Unknown surface: no limit");
    }

    @Test
    void buriedSectionsOutsideTheNearRadiusAreLeftOut() {
        int band = OffscreenSectionSweep.bandBottomSection(70, 1); // section 3
        assertTrue(OffscreenSectionSweep.inCaptureVolume(5, 0, 0, 2, 3, band), "Bottom of the band");
        assertTrue(OffscreenSectionSweep.inCaptureVolume(5, 10, 0, 2, 15, band), "Above the surface");
        assertFalse(OffscreenSectionSweep.inCaptureVolume(5, -1, 0, 2, 2, band), "Buried, far");
        assertTrue(OffscreenSectionSweep.inCaptureVolume(1, -2, 1, 2, -2, band), "Buried but around the camera");
        assertFalse(OffscreenSectionSweep.inCaptureVolume(1, -3, 1, 2, -3, band), "Below the near radius");
        assertTrue(OffscreenSectionSweep.inCaptureVolume(9, -9, 9, 2, -4, Integer.MIN_VALUE), "Limit off");
    }

    @Test
    void bandUsesTheLowestOfTheColumnAndItsFourNeighbours() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(4, -4, 24);
        sweep.recenter(0, 4, 0);
        Map<Long, Integer> heights = new HashMap<>();
        heights.put(key(0, 0), 100);
        heights.put(key(1, 0), 90);
        heights.put(key(-1, 0), 120);
        heights.put(key(0, 1), 40); // a ravine next door: section 2
        heights.put(key(1, 1), 0); // a diagonal does not count
        OffscreenSectionSweep.ColumnSurface surface =
                (cx, cz) -> heights.getOrDefault(key(cx, cz), OffscreenSectionSweep.NO_SURFACE);
        assertEquals(1, sweep.surfaceBandBottom(0, 0, surface, 1));
        heights.remove(key(0, 1));
        sweep.recenter(0, 5, 0); // a new pass re-reads surfaces
        assertEquals(4, sweep.surfaceBandBottom(0, 0, surface, 1), "Unknown neighbours are left out");
        heights.clear();
        sweep.recenter(0, 6, 0);
        assertEquals(Integer.MIN_VALUE, sweep.surfaceBandBottom(0, 0, surface, 1), "Nothing known: no limit");
    }

    @Test
    void surfacesAreReadOncePerPass() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(1, 0, 4);
        sweep.recenter(0, 0, 0);
        Map<Long, Integer> reads = new HashMap<>();
        int[] height = {64};
        OffscreenSectionSweep.ColumnSurface surface = (cx, cz) -> {
            reads.merge(key(cx, cz), 1, Integer::sum);
            return height[0];
        };
        assertEquals(3, sweep.surfaceBandBottom(0, 0, surface, 1));
        assertEquals(3, sweep.surfaceBandBottom(1, 0, surface, 1));
        assertEquals(3, sweep.surfaceBandBottom(-1, -1, surface, 1));
        for (int n : reads.values()) {
            assertEquals(1, n, "Each column read once per pass");
        }
        height[0] = 16; // the surface was dug out
        assertEquals(3, sweep.surfaceBandBottom(0, 0, surface, 1), "Cached within the pass");
        for (int i = 0; i < sweep.length(); i++) {
            sweep.advance();
        }
        sweep.advance(); // wraps: a new pass
        assertEquals(0, sweep.surfaceBandBottom(0, 0, surface, 1), "Re-read on the next pass");
        assertEquals(2, reads.get(key(0, 0)));
    }

    @Test
    void columnsOutsideTheCacheWindowAreReadUncached() {
        OffscreenSectionSweep sweep = new OffscreenSectionSweep();
        sweep.configure(1, 0, 4);
        sweep.recenter(0, 0, 0);
        int[] reads = {0};
        OffscreenSectionSweep.ColumnSurface surface = (cx, cz) -> {
            reads[0]++;
            return 64;
        };
        sweep.surfaceBandBottom(10, 10, surface, 1);
        sweep.surfaceBandBottom(10, 10, surface, 1);
        assertEquals(10, reads[0]);
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    @Test
    void onlyAMeshFromARealBuildCountsAsBuilt() {
        assertFalse(OffscreenSectionSweep.holdsBuiltMesh(true, false), "Never compiled");
        assertFalse(OffscreenSectionSweep.holdsBuiltMesh(false, true),
                "The empty mesh vanilla's occlusion graph stamps on air sections it never builds");
        assertTrue(OffscreenSectionSweep.holdsBuiltMesh(false, false));
    }

    @Test
    void skyAirSectionMarkedEmptyByVanillaIsNeverCompiled() {
        // Vanilla's occlusion graph marks every walked all-air section with the empty mesh and
        // leaves its rebuild flag set. Counting that as compiled admitted every sky section
        // above the terrain, all inside the surface band, so the sweep never settled.
        boolean built = OffscreenSectionSweep.holdsBuiltMesh(false, true);
        assertFalse(OffscreenSectionSweep.wantsCompile(true, true, true, built, false));
        assertFalse(OffscreenSectionSweep.wantsCompile(true, true, true, built, true));
    }

    @Test
    void builtSectionThatEmptiedIsStillRebuilt() {
        boolean built = OffscreenSectionSweep.holdsBuiltMesh(false, false);
        assertTrue(OffscreenSectionSweep.wantsCompile(true, true, true, built, false));
    }

    @Test
    void skippedBuriedCountDrains() {
        OffscreenSectionSweep.drainSkippedBuried();
        OffscreenSectionSweep.recordSkippedBuried(7);
        OffscreenSectionSweep.recordSkippedBuried(0);
        assertEquals(7, OffscreenSectionSweep.drainSkippedBuried());
        assertEquals(0, OffscreenSectionSweep.drainSkippedBuried());
    }

    @Test
    void scheduledCountDrains() {
        OffscreenSectionSweep.drainScheduled();
        OffscreenSectionSweep.recordScheduled(3);
        OffscreenSectionSweep.recordScheduled(0);
        OffscreenSectionSweep.recordScheduled(2);
        assertEquals(5, OffscreenSectionSweep.drainScheduled());
        assertEquals(0, OffscreenSectionSweep.drainScheduled());
    }
}
