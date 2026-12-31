/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonColumn;
import com.nvidia.rtxremix.core.terrain.lod.FarSurfaceInput;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * Far-mesh seams between columns over water: water surfaces meet at sea
 * level, walls under water stop at the seabed, and a neighbour that is not
 * there gets a lip, never a deep wall.
 */
class HorizonSeamTest {

    private static final int SEA = 63;
    private static final int BED = 50;
    private static final int BEACH = 64;

    private static void set(LodColumnBuilder.Layer layer, int cell, int height, String bucket, int category) {
        layer.set(cell, height, bucket, category, -1, 0, 0, 0f, 0f, 1f, 1f);
    }

    private static LodColumnBuilder.Layers ocean() {
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        for (int cell = 0; cell < 256; cell++) {
            set(layers.top, cell, SEA, "water", TerrainCategory.TRANSLUCENT);
            set(layers.floor, cell, BED, "sand", TerrainCategory.SOLID);
        }
        return layers;
    }

    private static LodColumnBuilder.Layers beach() {
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        for (int cell = 0; cell < 256; cell++) {
            set(layers.top, cell, BEACH, "grass", TerrainCategory.SOLID);
            set(layers.side, cell, BEACH, "grass_side", TerrainCategory.SOLID);
            set(layers.subsurface, cell, BEACH - 1, "dirt", TerrainCategory.SOLID);
        }
        return layers;
    }

    private static int[] filled(int value) {
        int[] edge = new int[16];
        Arrays.fill(edge, value);
        return edge;
    }

    private static int[][] edges(int[] top, int[] solid) {
        return new int[][] {top, top, top, top, solid, solid, solid, solid};
    }

    /** Lowest vertex Y of a bucket's quads, or of all quads when {@code bucket} is null. */
    private static float minY(LodColumnBuilder.QuadCollector collector, String bucket) {
        float min = Float.MAX_VALUE;
        for (LodColumnBuilder.Group g : collector.groups) {
            if (bucket != null && !g.bucket.equals(bucket)) continue;
            for (int v = 0; v < g.vertexCount; v++) min = Math.min(min, g.floats[v * 8 + 1]);
        }
        return min;
    }

    private static float maxY(LodColumnBuilder.QuadCollector collector, String bucket) {
        float max = -Float.MAX_VALUE;
        for (LodColumnBuilder.Group g : collector.groups) {
            if (bucket != null && !g.bucket.equals(bucket)) continue;
            for (int v = 0; v < g.vertexCount; v++) max = Math.max(max, g.floats[v * 8 + 1]);
        }
        return max;
    }

    private static boolean hasSides(LodColumnBuilder.QuadCollector collector, String bucket) {
        for (LodColumnBuilder.Group g : collector.groups) {
            if (!g.bucket.equals(bucket)) continue;
            for (int v = 0; v < g.vertexCount; v++) {
                if (g.floats[v * 8 + 4] == 0f) return true; // horizontal normal
            }
        }
        return false;
    }

    @Test
    void oceanBesideOceanAtSeaLevelHasNoWalls() {
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, ocean(),
                edges(filled(SEA), filled(BED)), 1);

        assertFalse(hasSides(quads, "water"), "water meets water at sea level");
        assertFalse(hasSides(quads, "sand"), "a flat seabed meets the neighbour's seabed");
        assertEquals(BED, minY(quads, null));
        assertArrayEquals(filled(SEA), Arrays.copyOf(quads.heights, 16), "neighbours see the sea");
        assertArrayEquals(filled(BED), Arrays.copyOf(quads.solidHeights, 16), "and the seabed under it");
    }

    @Test
    void oceanBesideAnAbsentNeighbourDropsALipNotAWall() {
        int[] absent = LodColumnBuilder.ABSENT_EDGE;
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, ocean(),
                edges(absent, absent), 1);

        assertTrue(minY(quads, "water") >= BED, "water walls stand on the seabed, never below it");
        assertTrue(minY(quads, null) >= BED - LodColumnBuilder.ABSENT_SKIRT_DEPTH,
                "no deep wall under the seabed toward a missing neighbour");
    }

    @Test
    void waterBesideLowerLandIsClosedFromSurfaceToThatLand() {
        int low = 45;
        int[][] edges = edges(filled(SEA), filled(BED));
        edges[3] = filled(low); // east: land below this column's seabed
        edges[7] = filled(low);
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, ocean(), edges, 1);

        assertEquals(BED, minY(quads, "water"), "the water wall stands on the seabed");
        assertTrue(hasSides(quads, "sand"), "the seabed's wall carries on below it");
        assertEquals(low, minY(quads, "sand"), "down to the lower land: no gap under the water");
    }

    /** Lowest and highest Y of quads on the plane x = 16 within {@code [z0, z1]}. */
    private static float[] eastWall(LodColumnBuilder.QuadCollector collector, float z0, float z1) {
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (LodColumnBuilder.Group g : collector.groups) {
            for (int q = 0; q < g.vertexCount / 4; q++) {
                boolean onPlane = true;
                boolean inside = true;
                for (int k = 0; k < 4; k++) {
                    int f = (q * 4 + k) * 8;
                    onPlane &= g.floats[f] == 16f;
                    inside &= g.floats[f + 2] >= z0 && g.floats[f + 2] <= z1;
                }
                if (!onPlane || !inside) continue;
                for (int k = 0; k < 4; k++) {
                    float y = g.floats[(q * 4 + k) * 8 + 1];
                    min = Math.min(min, y);
                    max = Math.max(max, y);
                }
            }
        }
        return new float[] {min, max};
    }

    /** Flat beach with a hill on the east border, rows z = 4 to 8. */
    private static LodColumnBuilder.Layers hill() {
        LodColumnBuilder.Layers layers = beach();
        for (int z = 4; z <= 8; z++) {
            int cell = z * 16 + 15;
            set(layers.top, cell, 80, "grass", TerrainCategory.SOLID);
            set(layers.side, cell, 80, "grass_side", TerrainCategory.SOLID);
            set(layers.subsurface, cell, 79, "dirt", TerrainCategory.SOLID);
        }
        return layers;
    }

    @Test
    void hillBesideAnAbsentNeighbourReachesTheGroundAroundIt() {
        int[][] edges = edges(filled(BEACH), filled(BEACH));
        edges[3] = LodColumnBuilder.ABSENT_EDGE;
        edges[7] = LodColumnBuilder.ABSENT_EDGE;
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, hill(), edges, 1);

        float[] wall = eastWall(quads, 4f, 9f);
        assertEquals(80f, wall[1]);
        assertEquals(BEACH, wall[0], "closed down to the column's ground, not a 4-block shell");
    }

    @Test
    void hillBesideAKnownLowerNeighbourReachesIt() {
        // A neighbour hidden because the loaded terrain shows it still gives its
        // heights (from the horizon or the loaded far mesh).
        int[][] edges = edges(filled(BEACH), filled(BEACH));
        edges[3] = filled(58);
        edges[7] = filled(58);
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, hill(), edges, 1);

        assertEquals(58f, eastWall(quads, 4f, 9f)[0]);
    }

    @Test
    void beachBesideOceanClosesDownToTheSeabedOnly() {
        int[][] edges = edges(filled(BEACH), filled(BEACH));
        edges[3] = filled(SEA); // east: the ocean's surface
        edges[7] = filled(BED); // and its seabed
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, beach(), edges, 1);

        assertEquals(BED, minY(quads, null), "the shore wall reaches the neighbour's seabed");
        assertEquals(BEACH, maxY(quads, null));
        assertTrue(hasSides(quads, "dirt"), "the shore wall shows the ground under the beach");
    }

    @Test
    void beachBesideAnAbsentNeighbourInTheHorizonKeepsALip() {
        int[] absent = LodColumnBuilder.ABSENT_EDGE;
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, beach(),
                edges(absent, absent), 1);

        assertEquals(BEACH - LodColumnBuilder.ABSENT_SKIRT_DEPTH, minY(quads, null),
                "no 64-block dirt wall toward a hole");
    }

    @Test
    void loadedFarMeshStillDropsDeepBesideFullDetail() {
        // A null edge on a loaded far mesh is a full-detail neighbour, which can
        // expose cliffs and caves below its surface.
        LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(0, 0, beach(), null, 1);

        assertEquals(BEACH - LodColumnBuilder.UNKNOWN_SKIRT_DEPTH, minY(quads, null));
    }


    @Test
    void horizonSolidHeightsAreTheBedUnderWater() {
        HorizonColumn data = new HorizonColumn(0, 0);
        data.topHeight[0] = SEA;
        data.floorHeight[0] = BED;
        data.topHeight[1] = BEACH;

        int[] solid = HorizonTerrain.solidHeights(data);

        assertEquals(BED, solid[0]);
        assertEquals(BEACH, solid[1]);
        assertEquals(FarSurfaceInput.NO_SURFACE, solid[2]);
    }
}
