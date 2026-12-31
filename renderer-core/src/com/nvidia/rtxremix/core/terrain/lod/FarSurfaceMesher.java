/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

import java.util.Arrays;

/**
 * Builds a far-terrain LOD surface for one chunk column: greedy-merged top
 * faces plus vertical skirts wherever the surface steps down.
 *
 * <p>The column is first reduced to a grid of {@code downsample x downsample}
 * cells (1, 2, 4, 8 or 16); a cell takes the highest height of its block
 * columns and the most common material among those that have a surface,
 * ties going to the lowest id. Top faces of adjacent cells with equal height
 * and material merge into maximal rectangles, scanning rows of increasing
 * {@code z} and widening along {@code x} first.</p>
 *
 * <p>Every cell edge where the neighbouring cell is lower gets a skirt facing
 * the lower cell, from the higher top down to the lower top, so the surface
 * is closed without either side relying on the other. Across columns a
 * coarse cell's neighbour edge is the lowest of the block heights it spans,
 * and any neighbour cell over that span, whatever factor the neighbour was
 * meshed at, is at least that high; so the higher side's skirt always reaches
 * the lower top and columns meshed at different factors still meet without
 * gaps. The cost is a skirt that may continue hidden below a neighbour's
 * surface. A span containing an unknown sample counts as unknown. Where
 * the neighbouring cell is unknown or has no surface, the skirt drops
 * {@link #unknownSkirtDepth()} blocks instead, or the side's own depth when
 * the input sets one; re-mesh the column when its
 * neighbour arrives. A cell's skirt floor, when set, bounds its skirts from
 * below whatever the neighbour.</p>
 *
 * <p>A skirt is drawn in up to two parts: its top {@link #SIDE_DEPTH} blocks
 * in the cell's side material and the rest in its subsurface material, so a
 * cliff shows the top block's side face over the ground beneath it. Where the
 * two materials are equal the skirt stays one part. A coarse cell takes its
 * side and subsurface materials from its highest block column, the first in
 * row order on a tie, and the lowest skirt floor of its block columns.
 * Collinear skirt parts with equal top, bottom and material merge into one
 * quad.</p>
 *
 * <p>Output order is fixed: top faces, then north, south, west and east
 * skirts; north and south skirts walk rows of increasing {@code z} along
 * {@code x}, west and east skirts walk columns of increasing {@code x} along
 * {@code z}. Within a line, side and subsurface parts are emitted as their
 * runs close. Scratch storage is sized for the
 * full-resolution worst case at construction, so {@link #mesh} allocates
 * nothing beyond the growth of an undersized output buffer. Not thread-safe;
 * use one mesher per worker.</p>
 */
public final class FarSurfaceMesher {
    public static final int DEFAULT_UNKNOWN_SKIRT_DEPTH = 4;
    /** Blocks at the top of a skirt drawn in the side material. */
    public static final int SIDE_DEPTH = 1;

    private static final int SIZE = FarSurfaceInput.SIZE;
    private static final int NO_SURFACE = FarSurfaceInput.NO_SURFACE;
    private static final int[] SKIRT_ORDER = {FarFace.NORTH, FarFace.SOUTH, FarFace.WEST, FarFace.EAST};

    private final int unknownSkirtDepth;

    private final int[] cellHeights = new int[FarSurfaceInput.CELLS];
    private final int[] cellMaterials = new int[FarSurfaceInput.CELLS];
    private final int[] cellSides = new int[FarSurfaceInput.CELLS];
    private final int[] cellSubsurfaces = new int[FarSurfaceInput.CELLS];
    private final int[] cellFloors = new int[FarSurfaceInput.CELLS];
    private final boolean[] merged = new boolean[FarSurfaceInput.CELLS];
    private final int[][] cellEdges = new int[4][SIZE];
    private final int[] sideDepths = new int[4];
    private final int[] sideFloors = new int[4];
    private final int[] materialScratch = new int[FarSurfaceInput.CELLS];

    private int grid;
    private int cellSize;

    /** Open skirt runs, upper (side) and lower (subsurface): start, top, bottom, material. */
    private final int[][] runs = new int[2][4];

    public FarSurfaceMesher() {
        this(DEFAULT_UNKNOWN_SKIRT_DEPTH);
    }

    public FarSurfaceMesher(int unknownSkirtDepth) {
        if (unknownSkirtDepth < 0) {
            throw new IllegalArgumentException("unknown skirt depth must not be negative: " + unknownSkirtDepth);
        }
        this.unknownSkirtDepth = unknownSkirtDepth;
    }

    public int unknownSkirtDepth() {
        return unknownSkirtDepth;
    }

    /**
     * Replaces the contents of {@code out} with the surface of {@code input}
     * at the given downsampling factor and returns the quad count.
     */
    public int mesh(FarSurfaceInput input, int downsample, FarSurfaceQuads out) {
        if (downsample <= 0 || downsample > SIZE || SIZE % downsample != 0) {
            throw new IllegalArgumentException("downsample must divide " + SIZE + ": " + downsample);
        }
        cellSize = downsample;
        grid = SIZE / downsample;
        out.clear();
        reduceCells(input);
        reduceEdges(input);
        emitTops(out);
        for (int face : SKIRT_ORDER) {
            emitSkirts(face, out);
        }
        return out.quadCount();
    }

    private void reduceCells(FarSurfaceInput input) {
        int[] heights = input.heights();
        int[] materials = input.materials();
        int[] sides = input.sideMaterials();
        int[] subsurfaces = input.subsurfaceMaterials();
        int[] floors = input.skirtFloors();
        int s = cellSize;
        for (int cz = 0; cz < grid; cz++) {
            for (int cx = 0; cx < grid; cx++) {
                int top = NO_SURFACE;
                int highest = -1;
                int floor = Integer.MAX_VALUE;
                int count = 0;
                for (int dz = 0; dz < s; dz++) {
                    int row = (cz * s + dz) * SIZE + cx * s;
                    for (int dx = 0; dx < s; dx++) {
                        int height = heights[row + dx];
                        if (height == NO_SURFACE) {
                            continue;
                        }
                        if (height > top) {
                            top = height;
                            highest = row + dx;
                        }
                        int blockFloor = floors[row + dx];
                        if (blockFloor == FarSurfaceInput.NO_FLOOR || blockFloor < floor) {
                            floor = blockFloor;
                        }
                        materialScratch[count++] = materials[row + dx];
                    }
                }
                int cell = cz * grid + cx;
                cellHeights[cell] = top;
                cellMaterials[cell] = count == 0 ? 0 : mostCommon(materialScratch, count);
                cellSides[cell] = highest < 0 ? 0 : sides[highest];
                cellSubsurfaces[cell] = highest < 0 ? 0 : subsurfaces[highest];
                cellFloors[cell] = count == 0 ? FarSurfaceInput.NO_FLOOR : floor;
            }
        }
    }

    private static int mostCommon(int[] values, int count) {
        int best = values[0];
        int bestCount = 0;
        for (int i = 0; i < count; i++) {
            int candidate = values[i];
            if (bestCount > 0 && candidate == best) {
                continue;
            }
            int occurrences = 0;
            for (int j = 0; j < count; j++) {
                if (values[j] == candidate) {
                    occurrences++;
                }
            }
            if (occurrences > bestCount || (occurrences == bestCount && candidate < best)) {
                best = candidate;
                bestCount = occurrences;
            }
        }
        return best;
    }

    private void reduceEdges(FarSurfaceInput input) {
        int s = cellSize;
        for (int side = 0; side < 4; side++) {
            int[] source = input.neighbourEdge(FarFace.NORTH + side);
            int[] target = cellEdges[side];
            int depth = input.unknownSkirtDepth(FarFace.NORTH + side);
            sideDepths[side] = depth < 0 ? unknownSkirtDepth : depth;
            sideFloors[side] = input.unknownSkirtFloor(FarFace.NORTH + side);
            for (int i = 0; i < grid; i++) {
                int floor = Integer.MAX_VALUE;
                for (int d = 0; d < s; d++) {
                    int height = source[i * s + d];
                    if (height == NO_SURFACE) {
                        floor = NO_SURFACE;
                        break;
                    }
                    if (height < floor) {
                        floor = height;
                    }
                }
                target[i] = floor;
            }
        }
    }

    /** Height of cell {@code (cx, cz)}, reading the neighbour edges one step outside the grid. */
    private int heightAt(int cx, int cz) {
        if (cz < 0) {
            return cellEdges[FarFace.NORTH - FarFace.NORTH][cx];
        }
        if (cz >= grid) {
            return cellEdges[FarFace.SOUTH - FarFace.NORTH][cx];
        }
        if (cx < 0) {
            return cellEdges[FarFace.WEST - FarFace.NORTH][cz];
        }
        if (cx >= grid) {
            return cellEdges[FarFace.EAST - FarFace.NORTH][cz];
        }
        return cellHeights[cz * grid + cx];
    }

    private void emitTops(FarSurfaceQuads out) {
        int g = grid;
        int s = cellSize;
        Arrays.fill(merged, 0, g * g, false);
        for (int z = 0; z < g; z++) {
            for (int x = 0; x < g; x++) {
                int cell = z * g + x;
                int height = cellHeights[cell];
                if (merged[cell] || height == NO_SURFACE) {
                    continue;
                }
                int material = cellMaterials[cell];
                int width = 1;
                while (x + width < g && matches(z * g + x + width, height, material)) {
                    width++;
                }
                int depth = 1;
                rows:
                while (z + depth < g) {
                    int row = (z + depth) * g + x;
                    for (int i = 0; i < width; i++) {
                        if (!matches(row + i, height, material)) {
                            break rows;
                        }
                    }
                    depth++;
                }
                for (int dz = 0; dz < depth; dz++) {
                    int row = (z + dz) * g + x;
                    for (int i = 0; i < width; i++) {
                        merged[row + i] = true;
                    }
                }
                out.addTop(x * s, z * s, (x + width) * s, (z + depth) * s, height, material);
            }
        }
    }

    private boolean matches(int cell, int height, int material) {
        return !merged[cell] && cellHeights[cell] == height && cellMaterials[cell] == material;
    }

    /**
     * Emits the skirts facing {@code face}. Each line of cells perpendicular
     * to the face is walked along the face's plane; each cell's skirt splits
     * into its side and subsurface parts, and consecutive parts with the same
     * top, bottom and material become one quad.
     */
    private void emitSkirts(int face, FarSurfaceQuads out) {
        int g = grid;
        int s = cellSize;
        boolean alongZ = face == FarFace.WEST || face == FarFace.EAST;
        int stepX = FarFace.normalX(face);
        int stepZ = FarFace.normalZ(face);
        boolean positive = stepX > 0 || stepZ > 0;
        int[] upper = runs[0];
        int[] lower = runs[1];
        for (int line = 0; line < g; line++) {
            int plane = (positive ? line + 1 : line) * s;
            upper[0] = -1;
            lower[0] = -1;
            for (int t = 0; t <= g; t++) {
                boolean present = false;
                int top = 0;
                int split = 0;
                int bottom = 0;
                int side = 0;
                int subsurface = 0;
                if (t < g) {
                    int cx = alongZ ? line : t;
                    int cz = alongZ ? t : line;
                    int cell = cz * g + cx;
                    int height = cellHeights[cell];
                    if (height != NO_SURFACE) {
                        int nx = cx + stepX;
                        int nz = cz + stepZ;
                        int neighbour = heightAt(nx, nz);
                        boolean outside = nx < 0 || nz < 0 || nx >= g || nz >= g;
                        int depth = outside ? sideDepths[face - FarFace.NORTH] : unknownSkirtDepth;
                        int floor = neighbour == NO_SURFACE ? height - depth : neighbour;
                        if (neighbour == NO_SURFACE && outside) {
                            floor = Math.min(floor, sideFloors[face - FarFace.NORTH]);
                        }
                        int bound = cellFloors[cell];
                        if (bound != FarSurfaceInput.NO_FLOOR && bound > floor) {
                            floor = bound;
                        }
                        if (floor < height) {
                            present = true;
                            top = height;
                            bottom = floor;
                            side = cellSides[cell];
                            subsurface = cellSubsurfaces[cell];
                            split = side == subsurface ? floor : Math.max(floor, height - SIDE_DEPTH);
                        }
                    }
                }
                feed(upper, present, t, top, split, side, face, plane, s, out);
                feed(lower, present && split > bottom, t, split, bottom, subsurface, face, plane, s, out);
            }
        }
    }

    /** Extends the open run with a part, or closes it and opens a new one. */
    private static void feed(int[] run, boolean present, int t, int top, int bottom, int material,
                             int face, int plane, int s, FarSurfaceQuads out) {
        boolean continues = present && run[0] >= 0
                && top == run[1] && bottom == run[2] && material == run[3];
        if (run[0] >= 0 && !continues) {
            out.addSide(face, plane, run[0] * s, t * s, run[2], run[1], run[3]);
            run[0] = -1;
        }
        if (present && run[0] < 0) {
            run[0] = t;
            run[1] = top;
            run[2] = bottom;
            run[3] = material;
        }
    }
}
