/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

import java.util.Arrays;

/**
 * Reusable surface description of one 16x16 chunk column for
 * {@link FarSurfaceMesher}.
 *
 * <p>Each block column {@code (x, z)} carries the Y of its top face plane
 * (the top block's Y plus one) and an opaque material id; cells with equal
 * height and equal id may be merged into one quad. {@link #NO_SURFACE} marks a
 * column with nothing to draw. Cells are stored row-major, {@code z * 16 + x},
 * and the arrays are live so a producer can fill them without copying.</p>
 *
 * <p>The four neighbour edges hold the heights of the adjacent cells just
 * outside this column, so skirts are cut to the neighbour's real height and
 * adjacent columns meet without gaps. {@link FarFace#NORTH} and
 * {@link FarFace#SOUTH} edges are indexed by local {@code x} (the
 * neighbour's {@code z = 15} and {@code z = 0} rows); {@link FarFace#WEST}
 * and {@link FarFace#EAST} edges are indexed by local {@code z} (the
 * neighbour's {@code x = 15} and {@code x = 0} columns). An entry equal to
 * {@link #UNKNOWN} means the neighbour is not loaded or has no surface there,
 * and the mesher drops a skirt of its configured depth instead, or of the
 * side's own depth when {@link #setUnknownSkirtDepth} gave one.</p>
 *
 * <p>Each cell also carries the materials its skirts use: a side material for
 * the top {@link FarSurfaceMesher#SIDE_DEPTH} blocks of a skirt, the face the
 * top block shows sideways, and a subsurface material for the rest, the block
 * under the surface. {@link #set(int, int, int, int)} uses the top material
 * for both. An optional per-cell skirt floor bounds how far a cell's skirts
 * drop, so a thin layer such as a tree canopy keeps short skirts; by default
 * it is {@link #NO_FLOOR} and skirts reach the lower neighbour.</p>
 *
 * <p>Not thread-safe; a producer owns one instance per worker.</p>
 */
public final class FarSurfaceInput {
    public static final int SIZE = 16;
    public static final int CELLS = SIZE * SIZE;

    /** Height of a block column that has no surface to draw. */
    public static final int NO_SURFACE = Integer.MIN_VALUE;
    /** Neighbour edge height that is not known; treated like {@link #NO_SURFACE}. */
    public static final int UNKNOWN = NO_SURFACE;
    /** Skirt floor of a cell whose skirts are not bounded. */
    public static final int NO_FLOOR = NO_SURFACE;

    private final int[] heights = new int[CELLS];
    private final int[] materials = new int[CELLS];
    private final int[] sideMaterials = new int[CELLS];
    private final int[] subsurfaceMaterials = new int[CELLS];
    private final int[] skirtFloors = new int[CELLS];
    private final int[][] edges = new int[4][SIZE];
    private final int[] unknownDepths = new int[4];
    private final int[] unknownFloors = new int[4];

    public FarSurfaceInput() {
        clear();
    }

    public static int index(int x, int z) {
        return z * SIZE + x;
    }

    /** Marks every cell as {@link #NO_SURFACE} and every neighbour as unknown. */
    public void clear() {
        Arrays.fill(heights, NO_SURFACE);
        Arrays.fill(materials, 0);
        Arrays.fill(sideMaterials, 0);
        Arrays.fill(subsurfaceMaterials, 0);
        Arrays.fill(skirtFloors, NO_FLOOR);
        for (int[] edge : edges) {
            Arrays.fill(edge, UNKNOWN);
        }
        Arrays.fill(unknownDepths, -1);
        Arrays.fill(unknownFloors, Integer.MAX_VALUE);
    }

    /**
     * A plane a skirt toward an unknown cell of the neighbour on {@code side}
     * always reaches, however short its depth: the skirt drops to the lower of
     * {@code height - depth} and this floor. {@link Integer#MAX_VALUE} for none.
     */
    public void setUnknownSkirtFloor(int side, int floor) {
        unknownFloors[sideIndex(side)] = floor;
    }

    public int unknownSkirtFloor(int side) {
        return unknownFloors[sideIndex(side)];
    }

    /**
     * Blocks a skirt drops toward an unknown cell of the neighbour on
     * {@code side}; negative for the mesher's configured depth.
     */
    public void setUnknownSkirtDepth(int side, int depth) {
        unknownDepths[sideIndex(side)] = depth;
    }

    /** The side's unknown skirt depth, negative for the mesher's own. */
    public int unknownSkirtDepth(int side) {
        return unknownDepths[sideIndex(side)];
    }

    /** Sets a cell whose skirts use its top material throughout. */
    public void set(int x, int z, int height, int material) {
        set(x, z, height, material, material, material);
    }

    /**
     * Sets a cell with separate skirt materials: {@code side} for the top
     * {@link FarSurfaceMesher#SIDE_DEPTH} blocks of a skirt, {@code subsurface}
     * below that. Clears the cell's skirt floor.
     */
    public void set(int x, int z, int height, int material, int side, int subsurface) {
        int index = index(x, z);
        heights[index] = height;
        materials[index] = material;
        sideMaterials[index] = side;
        subsurfaceMaterials[index] = subsurface;
        skirtFloors[index] = NO_FLOOR;
    }

    /**
     * Bounds the skirts of a cell that has a surface: none drops below
     * {@code floor}, even where the neighbour is lower or unknown.
     */
    public void setSkirtFloor(int x, int z, int floor) {
        skirtFloors[index(x, z)] = floor;
    }

    public void setNoSurface(int x, int z) {
        int index = index(x, z);
        heights[index] = NO_SURFACE;
        materials[index] = 0;
        sideMaterials[index] = 0;
        subsurfaceMaterials[index] = 0;
        skirtFloors[index] = NO_FLOOR;
    }

    public int height(int x, int z) {
        return heights[index(x, z)];
    }

    public int material(int x, int z) {
        return materials[index(x, z)];
    }

    public int sideMaterial(int x, int z) {
        return sideMaterials[index(x, z)];
    }

    public int subsurfaceMaterial(int x, int z) {
        return subsurfaceMaterials[index(x, z)];
    }

    public int skirtFloor(int x, int z) {
        return skirtFloors[index(x, z)];
    }

    /** Live side materials, indexed by {@link #index(int, int)}. */
    public int[] sideMaterials() {
        return sideMaterials;
    }

    /** Live subsurface materials, indexed by {@link #index(int, int)}. */
    public int[] subsurfaceMaterials() {
        return subsurfaceMaterials;
    }

    /** Live skirt floors, {@link #NO_FLOOR} where unbounded, indexed by {@link #index(int, int)}. */
    public int[] skirtFloors() {
        return skirtFloors;
    }

    /** Live heights, indexed by {@link #index(int, int)}. */
    public int[] heights() {
        return heights;
    }

    /** Live material ids, indexed by {@link #index(int, int)}. */
    public int[] materials() {
        return materials;
    }

    /** Live 16-entry edge of the neighbour on {@code side}, one of the four {@link FarFace} sides. */
    public int[] neighbourEdge(int side) {
        return edges[sideIndex(side)];
    }

    /** Copies a 16-entry neighbour edge, or marks it unknown when {@code edge} is null. */
    public void setNeighbourEdge(int side, int[] edge) {
        int[] target = edges[sideIndex(side)];
        if (edge == null) {
            Arrays.fill(target, UNKNOWN);
            return;
        }
        if (edge.length != SIZE) {
            throw new IllegalArgumentException("neighbour edge must have " + SIZE + " entries");
        }
        System.arraycopy(edge, 0, target, 0, SIZE);
    }

    public void setNeighbourUnknown(int side) {
        Arrays.fill(edges[sideIndex(side)], UNKNOWN);
    }

    private static int sideIndex(int side) {
        if (!FarFace.isSide(side)) {
            throw new IllegalArgumentException("not a horizontal side: " + side);
        }
        return side - FarFace.NORTH;
    }
}
