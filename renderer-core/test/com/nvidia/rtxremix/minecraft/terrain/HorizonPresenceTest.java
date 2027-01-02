/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.ErrorCode;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonColumn;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonLook;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonPalette;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonRings;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonSource;
import com.nvidia.rtxremix.minecraft.asset.RemixInstance;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The horizon's coverage and presence state: every column in the horizon that
 * the loaded terrain does not show is one the horizon holds, holes are asked
 * for again, and seams follow what the loaded terrain shows beside them.
 */
class HorizonPresenceTest {
    private static final RenderOrigin ORIGIN = new RenderOrigin((x, y, z) -> ErrorCode.SUCCESS);


    @TempDir
    Path dir;

    private HorizonTerrain horizon;

    @AfterEach
    void shutdown() {
        if (horizon != null) horizon.shutdown();
    }

    // --- rings ---

    /** Vanilla's round loading area: inside when the chunk-edge distance is under the radius. */
    private static boolean vanillaLoads(int dx, int dz, int view) {
        long x = Math.max(0, Math.abs(dx) - 1);
        long z = Math.max(0, Math.abs(dz) - 1);
        return x * x + z * z < (long) view * view;
    }

    @Test
    void everyUnloadedColumnInsideTheRadiusIsWanted() {
        int view = 32;
        int full = 8;
        int radius = HorizonRings.effectiveRadius(48, view);
        int first = HorizonRings.firstWantedRing(view, full);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int distance = Math.max(Math.abs(dx), Math.abs(dz));
                boolean wanted = HorizonRings.wantedAt(dx, dz, view, full, radius);
                if (distance >= full + 2 && !vanillaLoads(dx, dz, view)) {
                    assertTrue(wanted, "unloaded column " + dx + "," + dz + " shows the sky");
                }
                if (wanted) {
                    assertFalse(HorizonRings.releasedAt(dx, dz, view, full, radius),
                            "a wanted column is never released: " + dx + "," + dz);
                    assertTrue(distance >= first, "the walk reaches " + dx + "," + dz);
                }
            }
        }
        // The corner the old square inner ring left out.
        assertFalse(HorizonRings.wanted(24, HorizonRings.innerDistance(view, full), radius));
        assertTrue(HorizonRings.wantedAt(24, 24, view, full, radius));
    }

    @Test
    void cornersAreCoveredHoweverFarFullDetailIsSet() {
        for (int view : new int[] {8, 12, 16, 32}) {
            int radius = HorizonRings.effectiveRadius(64, view);
            for (int full = 2; full <= 32; full++) {
                int first = HorizonRings.firstWantedRing(view, full);
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        boolean wanted = HorizonRings.wantedAt(dx, dz, view, full, radius);
                        assertTrue(wanted || vanillaLoads(dx, dz, view),
                                "view " + view + ", detail " + full + ": " + dx + "," + dz + " shows the sky");
                        if (!wanted) continue;
                        assertFalse(HorizonRings.releasedAt(dx, dz, view, full, radius));
                        assertTrue(Math.max(Math.abs(dx), Math.abs(dz)) >= first);
                    }
                }
            }
        }
    }

    // --- state machine ---

    private static final class Loaded implements HorizonTerrain.Loaded {
        final Set<Long> showing = new HashSet<>();
        final Map<Long, int[]> lod = new HashMap<>();
        final Set<Long> heightChanges = new HashSet<>();

        @Override public boolean isColumnShowing(int cx, int cz) { return showing.contains(key(cx, cz)); }
        @Override public int[] lodHeightsOf(int cx, int cz) { return lod.get(key(cx, cz)); }
        @Override public int[] lodSolidHeightsOf(int cx, int cz) { return lod.get(key(cx, cz)); }
        @Override public void horizonHeightsChanged(int cx, int cz) { heightChanges.add(key(cx, cz)); }
        @Override public void retire(RemixInstance instance) { }
    }

    private static final class Source implements HorizonSource {
        private final Path dir;
        final Set<Long> absent = java.util.concurrent.ConcurrentHashMap.newKeySet();

        Source(Path dir) {
            this.dir = dir;
        }

        @Override public Path cacheDirectory() { return dir; }
        @Override public boolean canReadStorage() { return true; }
        @Override public long storageStamp(int cx, int cz) { return 1L; }

        @Override
        public HorizonColumn readStorage(int cx, int cz, HorizonPalette states, HorizonPalette biomes) {
            if (absent.contains(key(cx, cz))) return null;
            HorizonColumn column = new HorizonColumn(cx, cz);
            column.stamp = 1L;
            Arrays.fill(column.topHeight, (short) 63);
            Arrays.fill(column.floorHeight, (short) 50);
            return column;
        }

        @Override
        public HorizonColumn sampleLoaded(int cx, int cz, HorizonPalette states, HorizonPalette biomes) {
            return null;
        }

        @Override
        public HorizonLook look(String stateName, String biomeName) {
            return null;
        }
    }

    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private void run(Source source, int setting, int view, int full, BooleanSupplier until)
            throws InterruptedException {
        long deadline = System.nanoTime() + 20_000_000_000L;
        while (!until.getAsBoolean()) {
            if (System.nanoTime() > deadline) throw new AssertionError("horizon never settled");
            horizon.update(null, source, null, setting, view, full, 0, 0);
            Thread.sleep(1);
        }
    }

    @Test
    void cornersTheLoadedTerrainLeavesAreHorizonColumns() throws Exception {
        Loaded loaded = new Loaded();
        horizon = new HorizonTerrain(loaded, ORIGIN, (message, failure) -> { throw new AssertionError(message, failure); });
        Source source = new Source(dir);

        run(source, 12, 10, 2, () -> horizon.heightsOf(6, 6) != null);

        assertTrue(horizon.hasColumn(-6, 6), "every corner is covered");
        assertFalse(horizon.hasColumn(3, 0), "columns the loaded terrain surely shows are not");
    }

    @Test
    void aColumnWithNoDataIsAskedForAgainUntilItFills() throws Exception {
        Loaded loaded = new Loaded();
        horizon = new HorizonTerrain(loaded, ORIGIN, (message, failure) -> { throw new AssertionError(message, failure); });
        Source source = new Source(dir);
        source.absent.add(key(6, 0));

        run(source, 8, 4, 2, () -> horizon.isMissing(6, 0));
        // The chunk gets saved later, as the server's autosave does.
        source.absent.clear();
        run(source, 8, 4, 2, () -> !horizon.isMissing(6, 0));

        assertTrue(horizon.heightsOf(6, 0) != null, "the hole filled");
    }

    @Test
    void aHoleBetweenKnownGroundIsBridgedAndTheWorldsEdgeIsNot() throws Exception {
        Loaded loaded = new Loaded();
        horizon = new HorizonTerrain(loaded, ORIGIN, (message, failure) -> { throw new AssertionError(message, failure); });
        Source source = new Source(dir);
        source.absent.add(key(6, 0));
        source.absent.add(key(7, 0));
        for (int cz = -8; cz <= 8; cz++) source.absent.add(key(-8, cz)); // nothing known past it

        run(source, 8, 4, 2, () -> horizon.isBridged(6, 0) && horizon.isBridged(7, 0));

        assertTrue(horizon.isMissing(6, 0), "it still waits for its own data");
        assertTrue(horizon.heightsOf(6, 0)[0] == 63, "and shows its neighbour's ground");
        int[] frames = {0};
        run(source, 8, 4, 2, () -> frames[0]++ > 300);
        assertFalse(horizon.isBridged(-8, 0), "the edge of the known world stays open");

        source.absent.clear();
        run(source, 8, 4, 2, () -> !horizon.isMissing(6, 0));
        assertFalse(horizon.isBridged(6, 0), "its own data takes over");
    }

    @Test
    void aContinuedColumnMeetsTheOneItCopiesAtEqualHeights() {
        HorizonColumn from = new HorizonColumn(3, 5);
        for (int i = 0; i < HorizonColumn.CELLS; i++) from.topHeight[i] = (short) (i % 16 * 3 + i / 16);
        HorizonColumn next = from.continuedAt(4, 5);
        HorizonColumn after = from.continuedAt(5, 5);
        for (int z = 0; z < 16; z++) {
            assertTrue(from.topHeight[HorizonColumn.index(15, z)] == next.topHeight[HorizonColumn.index(0, z)]);
            assertTrue(next.topHeight[HorizonColumn.index(15, z)] == after.topHeight[HorizonColumn.index(0, z)]);
        }
    }

    @Test
    void presenceHidesAndSeamsFollowTheLoadedNeighbour() throws Exception {
        Loaded loaded = new Loaded();
        loaded.showing.add(key(5, 0));
        horizon = new HorizonTerrain(loaded, ORIGIN, (message, failure) -> { throw new AssertionError(message, failure); });
        Source source = new Source(dir);

        run(source, 8, 4, 2, () -> horizon.heightsOf(8, 0) != null && horizon.heightsOf(7, 0) != null);

        assertTrue(horizon.isLoadedShowing(5, 0), "a column the loaded terrain shows starts hidden");
        horizon.onLoadedPresence(5, 0, false);
        assertFalse(horizon.isLoadedShowing(5, 0), "and shows once the loaded column leaves");
        assertTrue(loaded.heightChanges.contains(key(7, 0)), "loaded far meshes hear of horizon heights");

        int[][] edges = horizon.currentEdges(8, 0);
        assertSame(LodColumnBuilder.ABSENT_EDGE, edges[3], "past the radius nothing is there");
        int[] sea = new int[16];
        Arrays.fill(sea, 63);
        int[] bed = new int[16];
        Arrays.fill(bed, 50);
        assertArrayEquals(sea, edges[2], "the horizon neighbour's sea level");
        assertArrayEquals(bed, edges[6], "and its seabed");

        int[][] beside = horizon.currentEdges(6, 0);
        assertArrayEquals(sea, beside[2], "a neighbour hidden by the loaded terrain still gives its heights");

        loaded.showing.add(key(9, 0)); // shown in full detail, no far mesh, no horizon data
        horizon.onLoadedPresence(9, 0, true);
        assertTrue(horizon.currentEdges(8, 0)[3] == null,
                "full detail with unknown heights takes a deep skirt, not a lip");

        int[] lod = new int[256];
        Arrays.fill(lod, 70);
        loaded.lod.put(key(9, 0), lod);
        horizon.onLoadedEdgesChanged(9, 0); // switched to its far mesh, still showing
        assertArrayEquals(Arrays.copyOf(lod, 16), horizon.currentEdges(8, 0)[3],
                "a loaded far mesh beside it gives its heights");
    }
}
