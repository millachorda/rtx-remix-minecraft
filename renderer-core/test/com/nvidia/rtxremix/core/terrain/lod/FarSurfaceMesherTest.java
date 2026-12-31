/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FarSurfaceMesherTest {

    private static final int SIZE = FarSurfaceInput.SIZE;
    private static final int[] SIDES = {FarFace.NORTH, FarFace.SOUTH, FarFace.WEST, FarFace.EAST};

    /** Axis-aligned extent of one output quad. */
    private record Box(int face, int material, float minX, float maxX, float minY, float maxY,
                       float minZ, float maxZ) {
    }

    private static Box box(FarSurfaceQuads quads, int quad) {
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int v = 0; v < FarSurfaceQuads.VERTICES_PER_QUAD; v++) {
            minX = Math.min(minX, quads.x(quad, v));
            maxX = Math.max(maxX, quads.x(quad, v));
            minY = Math.min(minY, quads.y(quad, v));
            maxY = Math.max(maxY, quads.y(quad, v));
            minZ = Math.min(minZ, quads.z(quad, v));
            maxZ = Math.max(maxZ, quads.z(quad, v));
        }
        return new Box(quads.face(quad), quads.material(quad), minX, maxX, minY, maxY, minZ, maxZ);
    }

    private static FarSurfaceInput flat(int height, int material) {
        FarSurfaceInput input = new FarSurfaceInput();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                input.set(x, z, height, material);
            }
        }
        return input;
    }

    private static void allEdges(FarSurfaceInput input, int height) {
        for (int side : SIDES) {
            Arrays.fill(input.neighbourEdge(side), height);
        }
    }

    /** Deterministic bumpy terrain with terraces, a hole, and mixed materials. */
    private static FarSurfaceInput steps(long seed) {
        FarSurfaceInput input = new FarSurfaceInput();
        long state = seed;
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                state = state * 6364136223846793005L + 1442695040888963407L;
                int noise = (int) ((state >>> 33) % 3);
                int height = 60 + (x / 4) * 2 + (z / 5) + (noise == 0 ? 1 : 0);
                input.set(x, z, height, (x + z) / 6);
            }
        }
        input.setNoSurface(9, 9);
        input.setNoSurface(10, 9);
        for (int i = 0; i < SIZE; i++) {
            input.neighbourEdge(FarFace.NORTH)[i] = 58 + i % 7;
            input.neighbourEdge(FarFace.SOUTH)[i] = 66 - i % 3;
            input.neighbourEdge(FarFace.WEST)[i] = 61;
        }
        input.neighbourEdge(FarFace.EAST)[3] = 70;
        input.neighbourEdge(FarFace.EAST)[4] = 50;
        return input;
    }

    // ---- reference model, written independently of the mesher ----

    private static int refHeight(FarSurfaceInput input, int s, int cx, int cz) {
        int top = FarSurfaceInput.NO_SURFACE;
        for (int z = cz * s; z < (cz + 1) * s; z++) {
            for (int x = cx * s; x < (cx + 1) * s; x++) {
                if (input.height(x, z) != FarSurfaceInput.NO_SURFACE) {
                    top = Math.max(top, input.height(x, z));
                }
            }
        }
        return top;
    }

    private static int refMaterial(FarSurfaceInput input, int s, int cx, int cz) {
        int best = 0;
        int bestCount = 0;
        for (int z = cz * s; z < (cz + 1) * s; z++) {
            for (int x = cx * s; x < (cx + 1) * s; x++) {
                if (input.height(x, z) == FarSurfaceInput.NO_SURFACE) {
                    continue;
                }
                int candidate = input.material(x, z);
                int count = 0;
                for (int zz = cz * s; zz < (cz + 1) * s; zz++) {
                    for (int xx = cx * s; xx < (cx + 1) * s; xx++) {
                        if (input.height(xx, zz) != FarSurfaceInput.NO_SURFACE
                                && input.material(xx, zz) == candidate) {
                            count++;
                        }
                    }
                }
                if (count > bestCount || (count == bestCount && candidate < best)) {
                    best = candidate;
                    bestCount = count;
                }
            }
        }
        return best;
    }

    /** Height just outside cell {@code (cx, cz)} in direction {@code face}. */
    private static int refNeighbour(FarSurfaceInput input, int s, int g, int cx, int cz, int face) {
        int nx = cx + FarFace.normalX(face);
        int nz = cz + FarFace.normalZ(face);
        if (nx >= 0 && nx < g && nz >= 0 && nz < g) {
            return refHeight(input, s, nx, nz);
        }
        int[] edge = input.neighbourEdge(face);
        int along = (face == FarFace.WEST || face == FarFace.EAST) ? cz : cx;
        int floor = Integer.MAX_VALUE;
        for (int i = along * s; i < (along + 1) * s; i++) {
            if (edge[i] == FarSurfaceInput.UNKNOWN) {
                return FarSurfaceInput.UNKNOWN;
            }
            floor = Math.min(floor, edge[i]);
        }
        return floor;
    }

    /**
     * Checks that every surface cell is covered by exactly one top quad at
     * its height and material, that every edge stepping down to a lower or
     * missing neighbour is covered by a skirt of exactly the right span, that
     * no other skirt area exists, and that every quad winds toward its normal.
     */
    private static void assertWatertight(FarSurfaceQuads quads, FarSurfaceInput input, int s, int depth) {
        int g = SIZE / s;
        Box[] boxes = new Box[quads.quadCount()];
        for (int q = 0; q < boxes.length; q++) {
            boxes[q] = box(quads, q);
            assertWinding(quads, q);
        }

        long expectedTopArea = 0;
        long expectedSkirtArea = 0;
        for (int cz = 0; cz < g; cz++) {
            for (int cx = 0; cx < g; cx++) {
                int height = refHeight(input, s, cx, cz);
                float centreX = (cx + 0.5f) * s;
                float centreZ = (cz + 0.5f) * s;
                int covering = 0;
                for (Box b : boxes) {
                    if (b.face() == FarFace.UP && b.minX() < centreX && centreX < b.maxX()
                            && b.minZ() < centreZ && centreZ < b.maxZ()) {
                        covering++;
                        assertEquals(height, b.minY(), "top height at " + cx + "," + cz);
                        assertEquals(refMaterial(input, s, cx, cz), b.material(), "top material at " + cx + "," + cz);
                    }
                }
                if (height == FarSurfaceInput.NO_SURFACE) {
                    assertEquals(0, covering, "no top over an empty cell at " + cx + "," + cz);
                    continue;
                }
                assertEquals(1, covering, "one top over cell " + cx + "," + cz);
                expectedTopArea += (long) s * s;

                for (int face : SIDES) {
                    int neighbour = refNeighbour(input, s, g, cx, cz, face);
                    int floor = neighbour == FarSurfaceInput.UNKNOWN ? height - depth : neighbour;
                    if (floor >= height) {
                        continue;
                    }
                    expectedSkirtArea += (long) (height - floor) * s;
                    assertTrue(hasSkirt(boxes, face, cx, cz, s, floor, height),
                            "skirt " + face + " at " + cx + "," + cz + " from " + height + " to " + floor);
                }
            }
        }

        long topArea = 0;
        long skirtArea = 0;
        for (Box b : boxes) {
            if (b.face() == FarFace.UP) {
                topArea += (long) ((b.maxX() - b.minX()) * (b.maxZ() - b.minZ()));
            } else {
                float width = (b.maxX() - b.minX()) + (b.maxZ() - b.minZ());
                skirtArea += (long) (width * (b.maxY() - b.minY()));
            }
        }
        assertEquals(expectedTopArea, topArea, "top area, so tops do not overlap");
        assertEquals(expectedSkirtArea, skirtArea, "skirt area, so no stray or doubled skirts");
    }

    private static boolean hasSkirt(Box[] boxes, int face, int cx, int cz, int s, int bottom, int top) {
        boolean alongZ = face == FarFace.WEST || face == FarFace.EAST;
        boolean positive = FarFace.normalX(face) + FarFace.normalZ(face) > 0;
        int line = alongZ ? cx : cz;
        float plane = (positive ? line + 1 : line) * s;
        float mid = ((alongZ ? cz : cx) + 0.5f) * s;
        for (Box b : boxes) {
            if (b.face() != face || b.minY() != bottom || b.maxY() != top) {
                continue;
            }
            if (alongZ && b.minX() == plane && b.minZ() < mid && mid < b.maxZ()) {
                return true;
            }
            if (!alongZ && b.minZ() == plane && b.minX() < mid && mid < b.maxX()) {
                return true;
            }
        }
        return false;
    }

    private static void assertWinding(FarSurfaceQuads quads, int q) {
        float ax = quads.x(q, 1) - quads.x(q, 0);
        float ay = quads.y(q, 1) - quads.y(q, 0);
        float az = quads.z(q, 1) - quads.z(q, 0);
        float bx = quads.x(q, 2) - quads.x(q, 0);
        float by = quads.y(q, 2) - quads.y(q, 0);
        float bz = quads.z(q, 2) - quads.z(q, 0);
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        int face = quads.face(q);
        assertEquals(Math.signum((float) FarFace.normalX(face)), Math.signum(nx), "winding x of quad " + q);
        assertEquals(Math.signum((float) FarFace.normalY(face)), Math.signum(ny), "winding y of quad " + q);
        assertEquals(Math.signum((float) FarFace.normalZ(face)), Math.signum(nz), "winding z of quad " + q);
    }

    // ---- tests ----

    @Test
    void flatColumnWithKnownNeighboursIsOneTopQuad() {
        FarSurfaceInput input = flat(64, 7);
        allEdges(input, 64);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(1, new FarSurfaceMesher().mesh(input, 1, quads));

        Box top = box(quads, 0);
        assertEquals(new Box(FarFace.UP, 7, 0, 16, 64, 64, 0, 16), top);
        assertEquals(4, quads.vertexCount());
        assertWatertight(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void topUvsTileInBlockUnits() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        FarSurfaceQuads quads = new FarSurfaceQuads();
        new FarSurfaceMesher().mesh(input, 1, quads);

        for (int v = 0; v < 4; v++) {
            assertEquals(quads.x(0, v), quads.u(0, v));
            assertEquals(quads.z(0, v), quads.v(0, v));
        }
    }

    @Test
    void checkerboardMaterialsNeverMerge() {
        FarSurfaceInput input = new FarSurfaceInput();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                input.set(x, z, 70, (x + z) & 1);
            }
        }
        allEdges(input, 70);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(FarSurfaceInput.CELLS, new FarSurfaceMesher().mesh(input, 1, quads));

        for (int q = 0; q < quads.quadCount(); q++) {
            Box b = box(quads, q);
            assertEquals(FarFace.UP, b.face());
            assertEquals(1f, b.maxX() - b.minX());
            assertEquals(1f, b.maxZ() - b.minZ());
            assertEquals(input.material((int) b.minX(), (int) b.minZ()), b.material());
        }
        assertWatertight(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void stripesMergeIntoMaximalRectangles() {
        FarSurfaceInput input = new FarSurfaceInput();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                input.set(x, z, 64, z < 4 ? 1 : 2);
            }
        }
        allEdges(input, 64);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(2, new FarSurfaceMesher().mesh(input, 1, quads));
        assertEquals(new Box(FarFace.UP, 1, 0, 16, 64, 64, 0, 4), box(quads, 0));
        assertEquals(new Box(FarFace.UP, 2, 0, 16, 64, 64, 4, 16), box(quads, 1));
    }

    @Test
    void singleStepGetsOneMergedSkirt() {
        FarSurfaceInput input = new FarSurfaceInput();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                input.set(x, z, x < 8 ? 70 : 64, 3);
            }
        }
        for (int i = 0; i < SIZE; i++) {
            int height = i < 8 ? 70 : 64;
            input.neighbourEdge(FarFace.NORTH)[i] = height;
            input.neighbourEdge(FarFace.SOUTH)[i] = height;
            input.neighbourEdge(FarFace.WEST)[i] = 70;
            input.neighbourEdge(FarFace.EAST)[i] = 64;
        }
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(3, new FarSurfaceMesher().mesh(input, 1, quads));
        assertEquals(new Box(FarFace.UP, 3, 0, 8, 70, 70, 0, 16), box(quads, 0));
        assertEquals(new Box(FarFace.UP, 3, 8, 16, 64, 64, 0, 16), box(quads, 1));
        assertEquals(new Box(FarFace.EAST, 3, 8, 8, 64, 70, 0, 16), box(quads, 2));
        assertWatertight(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void stepTerrainIsWatertight() {
        for (long seed = 1; seed <= 8; seed++) {
            FarSurfaceInput input = steps(seed);
            FarSurfaceQuads quads = new FarSurfaceQuads();
            new FarSurfaceMesher().mesh(input, 1, quads);
            assertWatertight(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
        }
    }

    @Test
    void sideUvsRunAcrossTheFaceAndDownTheHeight() {
        FarSurfaceInput input = flat(64, 1);
        FarSurfaceQuads quads = new FarSurfaceQuads();
        new FarSurfaceMesher().mesh(input, 1, quads);

        for (int q = 0; q < quads.quadCount(); q++) {
            int face = quads.face(q);
            if (face == FarFace.UP) {
                continue;
            }
            for (int v = 0; v < 4; v++) {
                // Adding 0f folds -0f into 0f so the float comparison ignores the sign of zero.
                assertEquals(-quads.y(q, v) + 0f, quads.v(q, v) + 0f);
                float expectedU = switch (face) {
                    case FarFace.NORTH -> -quads.x(q, v);
                    case FarFace.SOUTH -> quads.x(q, v);
                    case FarFace.WEST -> quads.z(q, v);
                    default -> -quads.z(q, v);
                };
                assertEquals(expectedU + 0f, quads.u(q, v) + 0f);
            }
        }
    }

    @Test
    void unknownNeighbourDropsConfiguredSkirt() {
        FarSurfaceInput input = flat(64, 2);
        allEdges(input, 64);
        input.setNeighbourUnknown(FarFace.EAST);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(2, new FarSurfaceMesher().mesh(input, 1, quads));
        assertEquals(new Box(FarFace.EAST, 2, 16, 16, 60, 64, 0, 16), box(quads, 1));

        assertEquals(2, new FarSurfaceMesher(10).mesh(input, 1, quads));
        assertEquals(new Box(FarFace.EAST, 2, 16, 16, 54, 64, 0, 16), box(quads, 1));
        assertWatertight(quads, input, 1, 10);
    }

    @Test
    void allNeighboursUnknownSkirtEveryBorderInFixedOrder() {
        FarSurfaceInput input = flat(64, 2);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(5, new FarSurfaceMesher().mesh(input, 1, quads));
        assertEquals(FarFace.UP, quads.face(0));
        assertEquals(new Box(FarFace.NORTH, 2, 0, 16, 60, 64, 0, 0), box(quads, 1));
        assertEquals(new Box(FarFace.SOUTH, 2, 0, 16, 60, 64, 16, 16), box(quads, 2));
        assertEquals(new Box(FarFace.WEST, 2, 0, 0, 60, 64, 0, 16), box(quads, 3));
        assertEquals(new Box(FarFace.EAST, 2, 16, 16, 60, 64, 0, 16), box(quads, 4));
        assertWatertight(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void holeInsideColumnIsSkirtedLikeAnUnknownNeighbour() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        input.setNoSurface(5, 5);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        new FarSurfaceMesher().mesh(input, 1, quads);

        int skirts = 0;
        for (int q = 0; q < quads.quadCount(); q++) {
            if (quads.face(q) != FarFace.UP) {
                skirts++;
                Box b = box(quads, q);
                assertEquals(60f, b.minY());
                assertEquals(64f, b.maxY());
            }
        }
        assertEquals(4, skirts);
        assertWatertight(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void zeroDepthDropsNoSkirtAtUnknownNeighbours() {
        FarSurfaceInput input = flat(64, 1);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(1, new FarSurfaceMesher(0).mesh(input, 1, quads));
    }

    @Test
    void downsampleTwoTakesMaxHeightAndMostCommonMaterial() {
        // Tops take the most common material; skirts the highest block column's side.
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        input.set(0, 0, 64, 1);
        input.set(1, 0, 65, 2);
        input.set(0, 1, 66, 2);
        input.set(1, 1, 67, 3);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(7, new FarSurfaceMesher().mesh(input, 2, quads));
        assertEquals(new Box(FarFace.UP, 2, 0, 2, 67, 67, 0, 2), box(quads, 0));
        assertEquals(new Box(FarFace.UP, 1, 2, 16, 64, 64, 0, 16), box(quads, 1));
        assertEquals(new Box(FarFace.UP, 1, 0, 2, 64, 64, 2, 16), box(quads, 2));
        assertEquals(new Box(FarFace.NORTH, 3, 0, 2, 64, 67, 0, 0), box(quads, 3));
        assertEquals(new Box(FarFace.SOUTH, 3, 0, 2, 64, 67, 2, 2), box(quads, 4));
        assertEquals(new Box(FarFace.WEST, 3, 0, 0, 64, 67, 0, 2), box(quads, 5));
        assertEquals(new Box(FarFace.EAST, 3, 2, 2, 64, 67, 0, 2), box(quads, 6));
        assertWatertight(quads, input, 2, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void downsampleMaterialTieGoesToLowestId() {
        FarSurfaceInput input = flat(64, 9);
        allEdges(input, 64);
        input.set(0, 0, 64, 5);
        input.set(1, 0, 64, 4);
        input.set(0, 1, 64, 5);
        input.set(1, 1, 64, 4);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        new FarSurfaceMesher().mesh(input, 2, quads);

        assertEquals(new Box(FarFace.UP, 4, 0, 2, 64, 64, 0, 2), box(quads, 0));
    }

    @Test
    void downsampleIgnoresEmptyBlocksInACell() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        input.setNoSurface(0, 0);
        input.setNoSurface(1, 0);
        input.setNoSurface(0, 1);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(1, new FarSurfaceMesher().mesh(input, 2, quads));
    }

    @Test
    void downsampleFourIsWatertightAndCoarse() {
        for (long seed = 1; seed <= 8; seed++) {
            FarSurfaceInput input = steps(seed);
            FarSurfaceQuads quads = new FarSurfaceQuads();
            new FarSurfaceMesher().mesh(input, 4, quads);
            assertWatertight(quads, input, 4, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
            for (int q = 0; q < quads.quadCount(); q++) {
                Box b = box(quads, q);
                assertEquals(0f, b.minX() % 4);
                assertEquals(0f, b.maxX() % 4);
                assertEquals(0f, b.minZ() % 4);
                assertEquals(0f, b.maxZ() % 4);
            }
        }
    }

    @Test
    void downsampleTwoIsWatertight() {
        for (long seed = 1; seed <= 8; seed++) {
            FarSurfaceInput input = steps(seed);
            FarSurfaceQuads quads = new FarSurfaceQuads();
            new FarSurfaceMesher().mesh(input, 2, quads);
            assertWatertight(quads, input, 2, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
        }
    }

    @Test
    void coarseEdgeSkirtsReachTheLowestNeighbourSample() {
        FarSurfaceInput input = flat(70, 1);
        allEdges(input, 70);
        int[] east = input.neighbourEdge(FarFace.EAST);
        east[0] = 64;
        east[1] = 80;
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(2, new FarSurfaceMesher().mesh(input, 2, quads));
        assertEquals(new Box(FarFace.EAST, 1, 16, 16, 64, 70, 0, 2), box(quads, 1));
    }

    @Test
    void outputIsDeterministic() {
        FarSurfaceMesher mesher = new FarSurfaceMesher();
        FarSurfaceQuads first = new FarSurfaceQuads();
        FarSurfaceQuads second = new FarSurfaceQuads();
        mesher.mesh(steps(3), 1, first);
        mesher.mesh(steps(5), 2, second);
        mesher.mesh(steps(3), 1, second);

        assertEquals(first.quadCount(), second.quadCount());
        int floats = first.quadCount() * FarSurfaceQuads.FLOATS_PER_QUAD;
        assertArrayEquals(Arrays.copyOf(first.vertices(), floats), Arrays.copyOf(second.vertices(), floats));
        for (int q = 0; q < first.quadCount(); q++) {
            assertEquals(first.face(q), second.face(q));
            assertEquals(first.material(q), second.material(q));
        }
    }

    @Test
    void bufferStopsGrowingAfterWarmup() {
        FarSurfaceInput worst = new FarSurfaceInput();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                worst.set(x, z, ((x + z) & 1) == 0 ? 64 : 65, x * SIZE + z);
            }
        }
        FarSurfaceMesher mesher = new FarSurfaceMesher();
        FarSurfaceQuads quads = new FarSurfaceQuads(4);
        int warm = mesher.mesh(worst, 1, quads);
        assertTrue(warm <= FarSurfaceQuads.MAX_QUADS_PER_COLUMN);
        assertTrue(quads.capacity() >= warm);
        int capacity = quads.capacity();
        float[] vertices = quads.vertices();

        for (int round = 0; round < 20; round++) {
            mesher.mesh(worst, 1, quads);
            mesher.mesh(steps(round), 1 << (round % 3), quads);
            mesher.mesh(flat(64, round), 1, quads);
            assertEquals(capacity, quads.capacity());
            assertSame(vertices, quads.vertices());
        }

        FarSurfaceQuads presized = new FarSurfaceQuads(FarSurfaceQuads.MAX_QUADS_PER_COLUMN);
        float[] presizedVertices = presized.vertices();
        mesher.mesh(worst, 1, presized);
        assertSame(presizedVertices, presized.vertices());
    }

    // ---- side and subsurface skirts ----

    /** Index of the first highest block column in a coarse cell, the one that names its skirt looks. */
    private static int refHighest(FarSurfaceInput input, int s, int cx, int cz) {
        int best = -1;
        int top = FarSurfaceInput.NO_SURFACE;
        for (int z = cz * s; z < (cz + 1) * s; z++) {
            for (int x = cx * s; x < (cx + 1) * s; x++) {
                int height = input.height(x, z);
                if (height != FarSurfaceInput.NO_SURFACE && height > top) {
                    top = height;
                    best = FarSurfaceInput.index(x, z);
                }
            }
        }
        return best;
    }

    /**
     * Checks that every skirt a cell needs is covered, along its middle, by
     * parts that stack exactly from the floor to the top: the top
     * {@link FarSurfaceMesher#SIDE_DEPTH} blocks in the side material, the
     * rest in the subsurface one; and that the total skirt area is exact.
     */
    private static void assertSplitSkirts(FarSurfaceQuads quads, FarSurfaceInput input, int s, int depth) {
        int g = SIZE / s;
        Box[] boxes = new Box[quads.quadCount()];
        for (int q = 0; q < boxes.length; q++) {
            boxes[q] = box(quads, q);
            assertWinding(quads, q);
        }
        long expectedSkirtArea = 0;
        for (int cz = 0; cz < g; cz++) {
            for (int cx = 0; cx < g; cx++) {
                int height = refHeight(input, s, cx, cz);
                if (height == FarSurfaceInput.NO_SURFACE) {
                    continue;
                }
                int highest = refHighest(input, s, cx, cz);
                int side = input.sideMaterials()[highest];
                int sub = input.subsurfaceMaterials()[highest];
                for (int face : SIDES) {
                    int neighbour = refNeighbour(input, s, g, cx, cz, face);
                    int floor = neighbour == FarSurfaceInput.UNKNOWN ? height - depth : neighbour;
                    if (floor >= height) {
                        continue;
                    }
                    expectedSkirtArea += (long) (height - floor) * s;
                    boolean alongZ = face == FarFace.WEST || face == FarFace.EAST;
                    boolean positive = FarFace.normalX(face) + FarFace.normalZ(face) > 0;
                    int line = alongZ ? cx : cz;
                    float plane = (positive ? line + 1 : line) * s;
                    float mid = ((alongZ ? cz : cx) + 0.5f) * s;
                    for (int y = floor; y < height; y++) {
                        float sample = y + 0.5f;
                        int expected = (side == sub || y >= height - FarSurfaceMesher.SIDE_DEPTH) ? side : sub;
                        int covering = 0;
                        for (Box b : boxes) {
                            if (b.face() != face || b.minY() > sample || b.maxY() < sample) {
                                continue;
                            }
                            boolean hit = alongZ
                                    ? b.minX() == plane && b.minZ() < mid && mid < b.maxZ()
                                    : b.minZ() == plane && b.minX() < mid && mid < b.maxX();
                            if (hit) {
                                covering++;
                                assertEquals(expected, b.material(),
                                        "skirt material " + face + " at " + cx + "," + cz + " y " + y);
                            }
                        }
                        assertEquals(1, covering, "skirt " + face + " at " + cx + "," + cz + " y " + y);
                    }
                }
            }
        }
        long skirtArea = 0;
        for (Box b : boxes) {
            if (b.face() != FarFace.UP) {
                float width = (b.maxX() - b.minX()) + (b.maxZ() - b.minZ());
                skirtArea += (long) (width * (b.maxY() - b.minY()));
            }
        }
        assertEquals(expectedSkirtArea, skirtArea, "skirt area, so no stray or doubled skirts");
    }

    /** {@link #steps} with side and subsurface materials of their own. */
    private static FarSurfaceInput layeredSteps(long seed) {
        FarSurfaceInput input = steps(seed);
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                int height = input.height(x, z);
                if (height == FarSurfaceInput.NO_SURFACE) {
                    continue;
                }
                int top = input.material(x, z);
                // Some cells skirt in one look throughout.
                int sub = (x + z) % 5 == 0 ? 100 + top : 200 + (z / 8);
                input.set(x, z, height, top, 100 + top, sub);
            }
        }
        return input;
    }

    @Test
    void cliffSkirtShowsTheSideFaceOverTheSubsurface() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        input.set(5, 5, 70, 1, 2, 3);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        int count = new FarSurfaceMesher().mesh(input, 1, quads);

        int sideQuads = 0;
        int subQuads = 0;
        for (int q = 0; q < count; q++) {
            Box b = box(quads, q);
            if (b.face() == FarFace.UP) {
                assertEquals(1, b.material(), "tops keep the top material");
            } else if (b.material() == 2) {
                sideQuads++;
                assertEquals(69f, b.minY());
                assertEquals(70f, b.maxY());
            } else {
                subQuads++;
                assertEquals(3, b.material());
                assertEquals(64f, b.minY());
                assertEquals(69f, b.maxY());
            }
        }
        assertEquals(4, sideQuads);
        assertEquals(4, subQuads);
        assertSplitSkirts(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void oneBlockStepUsesOnlyTheSideFace() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        input.set(5, 5, 65, 1, 2, 3);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(1 + 4 + 4, new FarSurfaceMesher().mesh(input, 1, quads));
        for (int q = 0; q < quads.quadCount(); q++) {
            Box b = box(quads, q);
            if (b.face() != FarFace.UP && b.minX() >= 5 && b.maxX() <= 6 && b.minZ() >= 5 && b.maxZ() <= 6) {
                assertEquals(2, b.material(), "a one-block skirt is all side face");
            }
        }
    }

    @Test
    void equalSideAndSubsurfaceKeepOneSkirtQuad() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        input.set(5, 5, 70, 1, 2, 2);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        assertEquals(1 + 4 + 4, new FarSurfaceMesher().mesh(input, 1, quads),
                "the plateau, the surrounding tops, and one skirt per side");
        assertSplitSkirts(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void splitSkirtPartsMergeAlongARidge() {
        FarSurfaceInput input = flat(64, 1);
        allEdges(input, 64);
        for (int x = 2; x < 10; x++) {
            input.set(x, 5, 70, 1, 2, 3);
        }
        FarSurfaceQuads quads = new FarSurfaceQuads();
        new FarSurfaceMesher().mesh(input, 1, quads);

        int northParts = 0;
        for (int q = 0; q < quads.quadCount(); q++) {
            Box b = box(quads, q);
            if (b.face() == FarFace.NORTH) {
                northParts++;
                assertEquals(2f, b.minX());
                assertEquals(10f, b.maxX());
            }
        }
        assertEquals(2, northParts, "one side part and one subsurface part along the whole ridge");
        assertSplitSkirts(quads, input, 1, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    @Test
    void layeredTerrainIsWatertightAtEveryDownsample() {
        for (int s : new int[] {1, 2, 4, 8, 16}) {
            for (long seed = 0; seed < 4; seed++) {
                FarSurfaceInput input = layeredSteps(seed);
                FarSurfaceQuads quads = new FarSurfaceQuads();
                new FarSurfaceMesher().mesh(input, s, quads);
                assertSplitSkirts(quads, input, s, FarSurfaceMesher.DEFAULT_UNKNOWN_SKIRT_DEPTH);
            }
        }
    }

    @Test
    void splitSkirtsStayWithinTheQuadBudget() {
        FarSurfaceInput single = steps(3);
        FarSurfaceInput layered = layeredSteps(3);
        FarSurfaceMesher mesher = new FarSurfaceMesher();
        FarSurfaceQuads quads = new FarSurfaceQuads(FarSurfaceQuads.MAX_QUADS_PER_COLUMN);
        int before = mesher.mesh(single, 1, quads);
        int after = mesher.mesh(layered, 1, quads);
        assertTrue(after <= 2 * before, after + " quads against " + before + " with one skirt look");

        FarSurfaceInput worst = new FarSurfaceInput();
        for (int z = 0; z < SIZE; z++) {
            for (int x = 0; x < SIZE; x++) {
                worst.set(x, z, ((x + z) & 1) == 0 ? 64 : 70, x * SIZE + z, 1000 + x, 2000 + z);
            }
        }
        float[] vertices = quads.vertices();
        assertTrue(mesher.mesh(worst, 1, quads) <= FarSurfaceQuads.MAX_QUADS_PER_COLUMN);
        assertSame(vertices, quads.vertices(), "a presized buffer never grows");
    }

    // ---- skirt floors ----

    @Test
    void skirtFloorBoundsSkirtsAtUnknownAndLowerNeighbours() {
        FarSurfaceInput input = new FarSurfaceInput();
        input.set(4, 4, 80, 9);
        input.setSkirtFloor(4, 4, 77);
        input.set(5, 4, 79, 9);
        input.setSkirtFloor(5, 4, 76);
        FarSurfaceQuads quads = new FarSurfaceQuads();

        new FarSurfaceMesher(64).mesh(input, 1, quads);

        for (int q = 0; q < quads.quadCount(); q++) {
            Box b = box(quads, q);
            if (b.face() == FarFace.UP) {
                continue;
            }
            if (b.face() == FarFace.EAST && b.minX() == 5f) {
                assertEquals(79f, b.minY(), "toward a lower canopy cell the skirt stops at its top");
                assertEquals(80f, b.maxY());
            } else if (b.maxY() == 80f) {
                assertEquals(77f, b.minY(), "toward nothing the skirt stops at the floor");
            } else {
                assertEquals(76f, b.minY());
                assertEquals(79f, b.maxY());
            }
        }
    }

    @Test
    void clearingResetsSkirtFloorsAndLooks() {
        FarSurfaceInput input = new FarSurfaceInput();
        input.set(1, 1, 70, 1, 2, 3);
        input.setSkirtFloor(1, 1, 69);
        input.clear();
        assertEquals(FarSurfaceInput.NO_FLOOR, input.skirtFloor(1, 1));
        input.set(1, 1, 70, 4);
        assertEquals(4, input.sideMaterial(1, 1));
        assertEquals(4, input.subsurfaceMaterial(1, 1));
        assertEquals(FarSurfaceInput.NO_FLOOR, input.skirtFloor(1, 1));
    }

    @Test
    void rejectsUnsupportedDownsample() {
        FarSurfaceMesher mesher = new FarSurfaceMesher();
        FarSurfaceInput input = flat(64, 1);
        FarSurfaceQuads quads = new FarSurfaceQuads();
        assertThrows(IllegalArgumentException.class, () -> mesher.mesh(input, 3, quads));
        assertThrows(IllegalArgumentException.class, () -> mesher.mesh(input, 0, quads));
        assertThrows(IllegalArgumentException.class, () -> new FarSurfaceMesher(-1));
    }
}
