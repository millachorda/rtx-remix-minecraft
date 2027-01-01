/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.ErrorCode;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.MaterialInfo;
import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.TerrainSectionSnapshot;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonColumn;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonLook;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonTileCodec;
import com.nvidia.rtxremix.core.terrain.lod.FarColumnDetail;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionMeshData;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class LodColumnBuilderTest {

    private static final RemixMaterial MATERIAL = new RemixMaterial((MaterialInfo) null);

    @Test
    void flatColumnBecomesOneTopAndFourSkirts() {
        QuadWriter solid = new QuadWriter();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) solid.top(x, z, 4f, 1f, 0xFF00FF00);
        }
        LodColumnBuilder.Result result = new LodColumnBuilder().build(0, 0,
                List.of(snapshot(4, solid.surface(TerrainCategory.SOLID, "solid"))),
                null, 1, key -> MATERIAL);
        try {
            assertEquals(1, result.pages().length);
            assertEquals(TerrainCategory.SOLID, result.pages()[0].category());
            assertEquals(10, result.triangles(), "One merged top plus one skirt per border");
            assertEquals(68, result.heights()[0]);
            assertEquals(68, result.heights()[255]);
        } finally {
            dispose(result);
        }
    }

    @Test
    void samplingKeepsTheHighestFullFaceAndIgnoresSmallTops() {
        QuadWriter low = new QuadWriter();
        low.top(3, 3, 2f, 1f, 1);
        QuadWriter high = new QuadWriter();
        high.top(3, 3, 9f, 1f, 2);
        QuadWriter torchTop = new QuadWriter();
        torchTop.top(3, 3, 14f, 0.125f, 3);
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();

        LodColumnBuilder.sample(0, 0, List.of(
                snapshot(0, low.surface(TerrainCategory.SOLID, "solid")),
                snapshot(0, high.surface(TerrainCategory.CUTOUT, "cutout_mipped")),
                snapshot(0, torchTop.surface(TerrainCategory.CUTOUT, "cutout"))), layers);
        LodColumnBuilder.Layer top = layers.top;

        int cell = 3 * 16 + 3;
        assertEquals(9f, top.height[cell]);
        assertEquals("cutout_mipped", top.bucket[cell]);
        assertEquals(2, top.color[cell]);
        assertFalse(top.present(0));
    }

    @Test
    void waterKeepsItsSurfaceAndGetsABedBelow() {
        QuadWriter bed = new QuadWriter();
        QuadWriter water = new QuadWriter();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                bed.top(x, z, 2f, 1f, 0xFFFFFFFF);
                water.top(x, z, 6f, 1f, 0xFF3355FF);
            }
        }
        LodColumnBuilder.Result result = new LodColumnBuilder().build(0, 0, List.of(
                        snapshot(3, bed.surface(TerrainCategory.SOLID, "solid")),
                        snapshot(3, water.surface(TerrainCategory.TRANSLUCENT, "water"))),
                null, 1, key -> MATERIAL);
        try {
            List<Integer> categories = new ArrayList<>();
            for (BlockMeshBuilder.MeshPage page : result.pages()) categories.add(page.category());
            assertTrue(categories.contains(TerrainCategory.SOLID), "The bed is meshed");
            assertTrue(categories.contains(TerrainCategory.TRANSLUCENT), "The water surface is meshed");
            assertEquals(54, result.heights()[0], "Neighbours see the water surface");
        } finally {
            dispose(result);
        }
    }

    @Test
    void knownNeighbourEdgeCutsTheSkirt() {
        QuadWriter solid = new QuadWriter();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) solid.top(x, z, 4f, 1f, 1);
        }
        int[] sameHeight = new int[16];
        java.util.Arrays.fill(sameHeight, 68);
        int[][] edges = {sameHeight, sameHeight, sameHeight, sameHeight};
        LodColumnBuilder.Result result = new LodColumnBuilder().build(0, 0,
                List.of(snapshot(4, solid.surface(TerrainCategory.SOLID, "solid"))),
                edges, 1, key -> MATERIAL);
        try {
            assertEquals(2, result.triangles(), "Neighbours at the same height need no skirts");
        } finally {
            dispose(result);
        }
    }

    private static final int GRASS = 0xFF00FF00;
    private static final int GRASS_SIDE = 0xFF80C080;
    private static final int DIRT = 0xFF806040;
    private static final int LEAVES = 0xFFFF80C0;
    private static final int LOG = 0xFF604020;

    /** A plateau, x < 8 at 74, beside a plain at 68, with the cliff's east faces captured. */
    private static List<TerrainSectionSnapshot> cliff() {
        QuadWriter tops = new QuadWriter();
        QuadWriter sides = new QuadWriter();
        QuadWriter under = new QuadWriter();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) tops.top(x, z, x < 8 ? 10f : 4f, 1f, GRASS);
            sides.east(7, 9, z, GRASS_SIDE);
            for (int y = 4; y < 9; y++) under.east(7, y, z, DIRT);
        }
        return List.of(
                snapshot(4, tops.surface(TerrainCategory.SOLID, "solid")),
                snapshot(4, sides.surface(TerrainCategory.SOLID, "grass_side")),
                snapshot(4, under.surface(TerrainCategory.SOLID, "dirt")));
    }

    @Test
    void cliffSidesSampleTheTopBlockFaceAndTheBlockUnderIt() {
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        LodColumnBuilder.sample(0, 0, cliff(), layers);

        int edge = 3 * 16 + 7;
        assertEquals(74f, layers.top.height[edge]);
        assertEquals(GRASS_SIDE, layers.side.color[edge], "top block's own side face");
        assertEquals("grass_side", layers.side.bucket[edge]);
        assertEquals(DIRT, layers.subsurface.color[edge], "the block right under it");
        assertEquals(73f, layers.subsurface.height[edge]);
        assertFalse(layers.side.present(3 * 16 + 3), "no side exposed inside the plateau");
        assertFalse(layers.side.present(3 * 16 + 8), "the plain's faces are not the cliff's");
    }

    @Test
    void cliffSkirtsUseTheSideFaceAndSubsurfaceLooks() {
        Set<String> buckets = new LinkedHashSet<>();
        LodColumnBuilder.Result result = new LodColumnBuilder().build(0, 0, cliff(), null, 1,
                key -> {
                    buckets.add(key);
                    return MATERIAL;
                });
        try {
            assertTrue(buckets.contains("grass_side"), "skirt tops in the side face: " + buckets);
            assertTrue(buckets.contains("dirt"), "deep skirts in the subsurface: " + buckets);
            assertTrue(buckets.contains("solid"), "tops keep the top look: " + buckets);
        } finally {
            dispose(result);
        }
    }

    @Test
    void skirtLooksFallBackToLearnedThenCommonThenTop() {
        LodColumnBuilder.Layer top = new LodColumnBuilder.Layer();
        int[] topApp = new int[256];
        int[] sideApp = new int[256];
        int[] subApp = new int[256];
        java.util.Arrays.fill(topApp, -1);
        java.util.Arrays.fill(sideApp, -1);
        java.util.Arrays.fill(subApp, -1);
        // Appearance ids: 0 grass top, 1 grass side, 2 dirt, 3 sand top, 4 stone top.
        for (int cell : new int[] {0, 1, 2, 3}) {
            top.set(cell, 70f, "solid", TerrainCategory.SOLID, 0, 0, 0, 0f, 0f, 1f, 1f);
            topApp[cell] = cell < 3 ? 0 : 3;
        }
        sideApp[0] = 1;
        subApp[0] = 2;
        LodColumnBuilder.resolveSkirtLooks(top, topApp, sideApp, subApp, 5);

        assertEquals(1, sideApp[1], "same top borrows the side face seen elsewhere");
        assertEquals(2, subApp[1]);
        assertEquals(3, sideApp[3], "a top never seen from the side skirts in itself");
        assertEquals(2, subApp[3], "below that, the column's common subsurface");

        LodColumnBuilder.Layer lone = new LodColumnBuilder.Layer();
        lone.set(0, 70f, "solid", TerrainCategory.SOLID, 0, 0, 0, 0f, 0f, 1f, 1f);
        int[] loneTop = new int[256];
        int[] loneSide = new int[256];
        int[] loneSub = new int[256];
        java.util.Arrays.fill(loneTop, -1);
        java.util.Arrays.fill(loneSide, -1);
        java.util.Arrays.fill(loneSub, -1);
        loneTop[0] = 4;
        LodColumnBuilder.resolveSkirtLooks(lone, loneTop, loneSide, loneSub, 5);
        assertEquals(4, loneSide[0]);
        assertEquals(4, loneSub[0], "with nothing known, skirts keep the top look as before");
    }

    /**
     * Ground at 68 under a 3x3 leaf crown topped at 76 with its underside at
     * 74, on a trunk at (6, 6) that hides the ground top there.
     */
    private static List<TerrainSectionSnapshot> tree() {
        QuadWriter ground = new QuadWriter();
        QuadWriter leaves = new QuadWriter().canopy();
        QuadWriter log = new QuadWriter().canopy();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (x != 6 || z != 6) ground.top(x, z, 4f, 1f, GRASS);
            }
        }
        for (int z = 5; z <= 7; z++) {
            for (int x = 5; x <= 7; x++) {
                leaves.top(x, z, 12f, 1f, LEAVES);
                if (x != 6 || z != 6) {
                    leaves.bottom(x, 10, z, LEAVES);
                }
            }
        }
        for (int y = 4; y < 10; y++) log.north(6, y, 6, LOG);
        return List.of(
                snapshot(4, ground.surface(TerrainCategory.SOLID, "solid")),
                snapshot(4, leaves.surface(TerrainCategory.CUTOUT, "leaves")),
                snapshot(4, log.surface(TerrainCategory.SOLID, "log")));
    }

    @Test
    void canopyIsNotTheGround() {
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        LodColumnBuilder.sample(0, 0, tree(), layers);
        LodColumnBuilder.settleCanopy(0, 0, layers);

        int trunk = 6 * 16 + 6;
        int leaf = 5 * 16 + 5;
        assertEquals(68, layers.top.blockHeight(leaf), "ground under the leaves");
        assertEquals(68, layers.top.blockHeight(trunk), "hidden ground under the trunk, from its lowest face");
        assertEquals(GRASS, layers.top.color[trunk], "in the look of the ground beside it");
        assertEquals(76, layers.canopy.blockHeight(leaf));
        assertEquals(76, layers.canopy.blockHeight(trunk));
        assertEquals(74, layers.canopyBottom[leaf], "skirts stop at the leaves' underside");
        assertEquals(76 - LodColumnBuilder.CANOPY_MAX_DEPTH, layers.canopyBottom[trunk],
                "and at most a few blocks down where the underside is hidden");
        assertFalse(layers.canopy.present(0));
    }

    @Test
    void treeBecomesACrownStandingOnTheGround() {
        Set<String> buckets = new LinkedHashSet<>();
        LodColumnBuilder.Result result = new LodColumnBuilder().build(0, 0, tree(), null, 1,
                key -> {
                    buckets.add(key);
                    return MATERIAL;
                });
        try {
            for (int cell = 0; cell < 256; cell++) {
                assertEquals(68, result.heights()[cell], "neighbours mesh against the ground at " + cell);
            }
            assertEquals(10 + 10 + 8, result.triangles(),
                    "flat ground (one top, four border skirts), one canopy box (one top, four short skirts),"
                            + " and the four walls of the body under it");
            assertTrue(buckets.contains("leaves"));
            assertFalse(buckets.contains("log"), "trunk side faces never become skirts");
        } finally {
            dispose(result);
        }
    }

    @Test
    void everyTreeReachesTheGroundUnderItsOverhang() {
        for (int downsample : new int[] {1, 2, 4}) {
            LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
            LodColumnBuilder.sample(0, 0, tree(), layers);
            LodColumnBuilder.QuadCollector collector =
                    LodColumnBuilder.collect(0, 0, layers, null, downsample);
            float lowest = Float.MAX_VALUE;
            float westWall = Float.MAX_VALUE;
            for (LodColumnBuilder.Group g : collector.groups) {
                if (!g.bucket.equals("leaves")) continue;
                for (int v = 0; v < g.vertexCount; v++) {
                    float y = g.floats[v * 8 + 1];
                    lowest = Math.min(lowest, y);
                    if (y < 70f) westWall = Math.min(westWall, g.floats[v * 8]);
                }
            }
            assertEquals(68f, lowest, "no gap over the ground at " + downsample);
            if (downsample == 1) assertEquals(6f, westWall, "narrower than the crown, which starts at 5");
        }
    }

    @Test
    void theBodyIsTheInsideOfAWoodAndTheTipOfAThinTree() {
        LodColumnBuilder.Layer canopy = new LodColumnBuilder.Layer();
        // A wood over the west half, a two-block-wide shrub, and a lone leaf.
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 8; x++) leaf(canopy, x, z, 80f);
        }
        leaf(canopy, 12, 4, 75f);
        leaf(canopy, 13, 4, 74f);
        leaf(canopy, 12, 12, 70f);
        boolean[] body = LodColumnBuilder.canopyBody(canopy);
        assertTrue(body[0], "the wood goes on past the column's border");
        assertTrue(body[8 * 16 + 6]);
        assertFalse(body[8 * 16 + 7], "its own edge overhangs");
        assertFalse(body[8 * 16 + 8]);
        assertTrue(body[4 * 16 + 12]);
        assertFalse(body[4 * 16 + 13]);
        assertTrue(body[12 * 16 + 12]);
    }

    private static void leaf(LodColumnBuilder.Layer canopy, int x, int z, float top) {
        canopy.set(z * 16 + x, top, "leaves", TerrainCategory.CUTOUT, LEAVES, 0, 0, 0f, 0f, 1f, 1f);
    }

    @Test
    void canopyWithNoGroundUnderItStaysTheSurface() {
        QuadWriter leaves = new QuadWriter().canopy();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) leaves.top(x, z, 12f, 1f, LEAVES);
        }
        LodColumnBuilder.Result result = new LodColumnBuilder().build(0, 0,
                List.of(snapshot(4, leaves.surface(TerrainCategory.CUTOUT, "leaves"))),
                null, 1, key -> MATERIAL);
        try {
            assertEquals(10, result.triangles(), "a closed crown is drawn as before");
            assertEquals(76, result.heights()[0]);
        } finally {
            dispose(result);
        }
    }

    @Test
    void columnPastTheFadeEndDropsItsCanopyAndKeepsTheGroundUnderIt() {
        Set<String> buckets = new LinkedHashSet<>();
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        LodColumnBuilder.sample(0, 0, tree(), layers);
        LodColumnBuilder.Result result = new LodColumnBuilder().buildFromLayers(0, 0, layers, null, 1,
                FarColumnDetail.ALL & ~FarColumnDetail.CANOPY,
                key -> {
                    buckets.add(key);
                    return MATERIAL;
                });
        try {
            assertEquals(10, result.triangles(), "only the flat ground: one top and four border skirts");
            assertFalse(buckets.contains("leaves"), "no canopy layer");
            for (int cell = 0; cell < 256; cell++) {
                assertEquals(68, result.heights()[cell], "the ground under the trees is filled in at " + cell);
            }
        } finally {
            dispose(result);
        }
    }

    @Test
    void farWaterIsOneFlatMaterialAcrossTheColumn() {
        for (int detail : new int[] {FarColumnDetail.ALL, FarColumnDetail.CANOPY}) {
            QuadWriter bed = new QuadWriter();
            QuadWriter water = new QuadWriter();
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    bed.top(x, z, 2f, 1f, 0xFFFFFFFF);
                    water.top(x, z, 6f, 1f, 0xFF3355FF);
                }
            }
            LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
            LodColumnBuilder.sample(3, -2, List.of(
                    new TerrainSectionSnapshot(48, 48, -32,
                            new SectionMeshData(List.of(bed.surface(TerrainCategory.SOLID, "solid")))),
                    new TerrainSectionSnapshot(48, 48, -32,
                            new SectionMeshData(List.of(water.surface(TerrainCategory.TRANSLUCENT, "water"))))),
                    layers);
            LodColumnBuilder.QuadCollector quads = LodColumnBuilder.collect(3, -2, layers, null, 1, detail);
            boolean rippled = (detail & FarColumnDetail.RIPPLED_WATER) != 0;
            int waterGroups = 0;
            for (LodColumnBuilder.Group group : quads.groups) {
                if (group.category != TerrainCategory.TRANSLUCENT) continue;
                waterGroups++;
                assertEquals(rippled ? "water" : LodColumnBuilder.FLAT_WATER_BUCKET, group.bucket);
                assertEquals(1f, group.floats[4], "flat up normal on every water vertex");
            }
            assertEquals(1, waterGroups, "one water surface for the whole column");
        }
    }

    @Test
    void downsampleGrowsWithDistancePastTheFullDetailRadius() {
        assertEquals(1, ColumnPublicationOrchestrator.lodDownsample(1));
        assertEquals(1, ColumnPublicationOrchestrator.lodDownsample(4));
        assertEquals(1, ColumnPublicationOrchestrator.lodDownsample(20));
        assertEquals(2, ColumnPublicationOrchestrator.lodDownsample(21));
        assertEquals(2, ColumnPublicationOrchestrator.lodDownsample(40));
    }

    /**
     * A cone tree in chunk (-3, -5), ground top at y 0 in section -1, the tree in
     * section 0: rings of leaves with tops at 4 (radius 2) and 6 (radius 1), a
     * leaf on the trunk topped at 9, trunk side faces from 0 to 8.
     */
    private static List<TerrainSectionSnapshot> coneTree() {
        QuadWriter ground = new QuadWriter();
        QuadWriter leaves = new QuadWriter().canopy();
        QuadWriter log = new QuadWriter().canopy();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                if (x != 8 || z != 8) ground.top(x, z, 16f, 1f, GRASS);
            }
        }
        for (int z = 6; z <= 10; z++) {
            for (int x = 6; x <= 10; x++) {
                int ring = Math.max(Math.abs(x - 8), Math.abs(z - 8));
                if (ring == 0) {
                    leaves.top(x, z, 9f, 1f, LEAVES);
                } else {
                    int y = ring == 2 ? 3 : 5;
                    leaves.top(x, z, y + 1f, 1f, LEAVES);
                    leaves.bottom(x, y, z, LEAVES);
                }
            }
        }
        for (int y = 0; y < 8; y++) log.north(8, y, 8, LOG);
        int cx = -3 * 16;
        int cz = -5 * 16;
        return List.of(
                new TerrainSectionSnapshot(cx, -16, cz, new SectionMeshData(List.of(
                        ground.surface(TerrainCategory.SOLID, "solid")))),
                new TerrainSectionSnapshot(cx, 0, cz, new SectionMeshData(List.of(
                        leaves.surface(TerrainCategory.CUTOUT, "leaves"),
                        log.surface(TerrainCategory.SOLID, "log")))));
    }

    /** Every vertex lies in the column and, for canopy, between the ground and the tree top. */
    private static void assertInColumn(LodColumnBuilder.QuadCollector collector, float ground,
                                       float treeTop, String context) {
        int canopyVertices = 0;
        for (LodColumnBuilder.Group g : collector.groups) {
            boolean canopy = g.bucket.equals("leaves");
            for (int v = 0; v < g.vertexCount; v++) {
                float x = g.floats[v * 8];
                float y = g.floats[v * 8 + 1];
                float z = g.floats[v * 8 + 2];
                String at = context + " " + g.bucket + " vertex (" + x + ", " + y + ", " + z + ")";
                assertTrue(x >= 0f && x <= 16f && z >= 0f && z <= 16f, at + " leaves the column");
                assertTrue(y <= treeTop, at + " above the tree top");
                if (canopy) {
                    canopyVertices++;
                    assertTrue(y >= ground, at + " below the ground");
                }
            }
        }
        assertTrue(canopyVertices > 0 || context.contains("nocanopy"), context + " has a canopy");
    }

    @Test
    void coneTreeCanopyStaysBetweenGroundAndTreeTopAtEveryDownsampleAndEdge() {
        int[] lower = new int[16];
        java.util.Arrays.fill(lower, -5);
        int[][][] edgeSets = {
                null,
                {LodColumnBuilder.ABSENT_EDGE, LodColumnBuilder.ABSENT_EDGE,
                        LodColumnBuilder.ABSENT_EDGE, LodColumnBuilder.ABSENT_EDGE},
                {lower, null, LodColumnBuilder.ABSENT_EDGE, lower},
        };
        for (int downsample : new int[] {1, 2, 4, 8, 16}) {
            for (int e = 0; e < edgeSets.length; e++) {
                for (int detail : new int[] {FarColumnDetail.ALL, FarColumnDetail.ALL & ~FarColumnDetail.CANOPY}) {
                    LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
                    LodColumnBuilder.sample(-3, -5, coneTree(), layers);
                    assertEquals(0, layers.top.blockHeight(8 * 16 + 8), "hidden ground under the trunk");
                    assertEquals(9, layers.canopy.blockHeight(8 * 16 + 8));
                    LodColumnBuilder.QuadCollector collector =
                            LodColumnBuilder.collect(-3, -5, layers, edgeSets[e], downsample, detail);
                    assertInColumn(collector, 0f, 9f, "downsample " + downsample + " edges " + e
                            + (detail == FarColumnDetail.ALL ? "" : " nocanopy"));
                }
            }
        }
    }

    @Test
    void horizonConeTreeCanopyStaysBetweenGroundAndTreeTop() {
        HorizonColumn data = new HorizonColumn(-3, -5);
        for (int cell = 0; cell < 256; cell++) {
            data.topHeight[cell] = 0;
            int x = cell & 15;
            int z = cell >> 4;
            int ring = Math.max(Math.abs(x - 8), Math.abs(z - 8));
            if (ring > 2) continue;
            data.canopyHeight[cell] = (short) (ring == 0 ? 9 : ring == 1 ? 6 : 4);
            data.canopyState[cell] = 1;
            // An unknown bottom on the rings, as an older tile or a sampler gap leaves it.
            data.canopyBottom[cell] = ring == 0 ? 6 : HorizonColumn.NO_SURFACE;
        }
        HorizonLook grass = new HorizonLook("solid", TerrainCategory.SOLID, -1, 0, 0, 0f, 0f, 1f, 1f);
        HorizonLook leaves = new HorizonLook("leaves", TerrainCategory.CUTOUT, -1, 0, 0, 0f, 0f, 1f, 1f);
        for (int downsample : new int[] {1, 2, 4, 8, 16}) {
            LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
            HorizonTerrain.fillLayers(data, (state, biome) -> state == 1 ? leaves : grass, layers);
            LodColumnBuilder.QuadCollector collector = LodColumnBuilder.collect(-3, -5, layers,
                    new int[][] {LodColumnBuilder.ABSENT_EDGE, null, LodColumnBuilder.ABSENT_EDGE, null},
                    downsample);
            assertInColumn(collector, 0f, 9f, "horizon downsample " + downsample);
        }
    }

    @Test
    void canopyFarAboveItsGroundIsDropped() {
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        for (int cell = 0; cell < 256; cell++) {
            layers.top.set(cell, 64f, "solid", TerrainCategory.SOLID, GRASS, 0, 0, 0f, 0f, 1f, 1f);
        }
        layers.canopy.set(0, 64f + LodColumnBuilder.MAX_CANOPY_RISE, "leaves", TerrainCategory.CUTOUT,
                LEAVES, 0, 0, 0f, 0f, 1f, 1f);
        layers.canopy.set(1, 65f + LodColumnBuilder.MAX_CANOPY_RISE, "leaves", TerrainCategory.CUTOUT,
                LEAVES, 0, 0, 0f, 0f, 1f, 1f);
        LodColumnBuilder.settleCanopy(-3, -5, layers);
        assertTrue(layers.canopy.present(0), "a tall tree is kept");
        assertFalse(layers.canopy.present(1), "a plate floating higher is dropped");
        assertEquals(64, layers.top.blockHeight(1), "the ground under it stays");

        // A plateau at 130 in the same column: leaves hanging off it over the low ground stay.
        layers.top.set(255, 130f, "solid", TerrainCategory.SOLID, GRASS, 0, 0, 0f, 0f, 1f, 1f);
        layers.canopy.set(1, 135f, "leaves", TerrainCategory.CUTOUT, LEAVES, 0, 0, 0f, 0f, 1f, 1f);
        LodColumnBuilder.settleCanopy(-3, -5, layers);
        assertTrue(layers.canopy.present(1), "overhanging leaves 71 over their own ground are kept");
    }

    @Test
    void horizonTileKeepsNegativeChunkCoordinates() throws Exception {
        HorizonColumn column = new HorizonColumn(-3, -5);
        column.topHeight[0] = 70;
        column.canopyHeight[0] = 75;
        byte[] bytes = HorizonTileCodec.encode("id", HorizonTileCodec.tileOf(-3), HorizonTileCodec.tileOf(-5),
                java.util.Map.of(HorizonTileCodec.localIndex(-3, -5), column));
        HorizonColumn decoded = HorizonTileCodec.decode(bytes, "id").columns.values().iterator().next();
        assertEquals(-3, decoded.cx);
        assertEquals(-5, decoded.cz);
        assertEquals(75, decoded.canopyHeight[0]);
        com.nvidia.rtxremix.Transform transform = com.nvidia.rtxremix.Transform.identity();
        RenderOrigin origin = new RenderOrigin((x, y, z) -> ErrorCode.SUCCESS);
        ColumnPublicationOrchestrator.placeColumn(transform, origin, -3, -5);
        assertEquals(-48f, transform.get(0, 3));
        assertEquals(0f, transform.get(1, 3), "far vertices carry absolute Y");
        assertEquals(-80f, transform.get(2, 3));

        origin.update(new Object(), 1_000_000.0, 600.0, -80.0);
        ColumnPublicationOrchestrator.placeColumn(transform, origin, 62_500, -5);
        assertEquals((float) (1_000_000.0 - origin.x()), transform.get(0, 3));
        assertEquals(-512f, transform.get(1, 3), "the origin's height comes off as well");
        assertEquals(-80f, transform.get(2, 3));
    }

    private static TerrainSectionSnapshot snapshot(int sectionY, SectionMeshData.Surface surface) {
        return new TerrainSectionSnapshot(0, sectionY * 16, 0, new SectionMeshData(List.of(surface)));
    }

    private static void dispose(LodColumnBuilder.Result result) {
        for (BlockMeshBuilder.MeshPage page : result.pages()) page.mesh().disposeData();
    }

    /** Writes upward quads in the captured vertex layout, section-local. */
    private static final class QuadWriter {
        private final ByteBuffer buffer = ByteBuffer.allocate(256 * 4 * HardcodedVertex.STRIDE)
                .order(ByteOrder.LITTLE_ENDIAN);
        private int vertices;

        private float nx;
        private float ny = 1f;
        private float nz;
        private int flags;

        /** Marks the quads written next as canopy, as the capture does for leaves and logs. */
        QuadWriter canopy() {
            flags = DirectQuadWriter.FLAG_CANOPY;
            return this;
        }

        void top(int x, int z, float y, float size, int color) {
            normal(0f, 1f, 0f);
            float x0 = x + (1f - size) / 2f;
            float z0 = z + (1f - size) / 2f;
            vertex(x0, y, z0, 0f, 0f, color);
            vertex(x0 + size, y, z0, 0.0625f, 0f, color);
            vertex(x0 + size, y, z0 + size, 0.0625f, 0.0625f, color);
            vertex(x0, y, z0 + size, 0f, 0.0625f, color);
        }

        /** The underside of block {@code (x, y, z)}. */
        void bottom(int x, int y, int z, int color) {
            normal(0f, -1f, 0f);
            vertex(x, y, z, 0f, 0f, color);
            vertex(x, y, z + 1, 0f, 0.0625f, color);
            vertex(x + 1, y, z + 1, 0.0625f, 0.0625f, color);
            vertex(x + 1, y, z, 0.0625f, 0f, color);
        }

        /** The east face of block {@code (x, y, z)}, on the plane {@code x + 1}. */
        void east(int x, int y, int z, int color) {
            normal(1f, 0f, 0f);
            vertex(x + 1, y, z, 0f, 0.0625f, color);
            vertex(x + 1, y + 1, z, 0f, 0f, color);
            vertex(x + 1, y + 1, z + 1, 0.0625f, 0f, color);
            vertex(x + 1, y, z + 1, 0.0625f, 0.0625f, color);
        }

        /** The north face of block {@code (x, y, z)}, on the plane {@code z}. */
        void north(int x, int y, int z, int color) {
            normal(0f, 0f, -1f);
            vertex(x, y, z, 0f, 0.0625f, color);
            vertex(x, y + 1, z, 0f, 0f, color);
            vertex(x + 1, y + 1, z, 0.0625f, 0f, color);
            vertex(x + 1, y, z, 0.0625f, 0.0625f, color);
        }

        private void normal(float x, float y, float z) {
            nx = x;
            ny = y;
            nz = z;
        }

        private void vertex(float x, float y, float z, float u, float v, int color) {
            int o = vertices * HardcodedVertex.STRIDE;
            buffer.putFloat(o, x).putFloat(o + 4, y).putFloat(o + 8, z);
            buffer.putFloat(o + 12, nx).putFloat(o + 16, ny).putFloat(o + 20, nz);
            buffer.putFloat(o + 24, u).putFloat(o + 28, v);
            buffer.putInt(o + 32, color);
            buffer.putInt(o + 36, HardcodedVertex.packHalf2x16(0f, 0f));
            buffer.putInt(o + 40, HardcodedVertex.packHalf2x16(0.0625f, 0.0625f));
            buffer.putInt(o + DirectQuadWriter.VERTEX_FLAGS_OFFSET, flags);
            vertices++;
        }

        SectionMeshData.Surface surface(int category, String bucket) {
            return new SectionMeshData.Surface(category, bucket, buffer, vertices,
                    vertices / 4 * 6, true);
        }
    }
}
