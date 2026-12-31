/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decides which sections vanilla left uncompiled get compiled for the capture anyway.
 *
 * <p>Vanilla compiles, and so the capture sees, only dirty sections that its own visibility
 * walk reached inside the camera frustum. A path tracer needs the rest of the full-detail
 * volume too: a section behind the camera, under an overhang or past a cave mouth still
 * casts shadows, shows in reflections, and fills the frame as soon as the camera turns.
 * Until something captures it, the terrain there is a hole that shows the sky.
 *
 * <p>This is the pure half of the policy. A sweep visits every section in the full-detail
 * box around the camera, columns nearest first and, within a column, outward from the
 * camera's section Y, a bounded number of sections per frame. The caller asks the world
 * about the section under the cursor and admits a compile when {@link #wantsCompile} holds,
 * up to {@link #admissions} per frame, so off-screen work only fills the compile queue
 * while vanilla's own on-screen compiles leave it short. Vanilla's queue polls nearest
 * first, so admitted work never delays an on-screen compile closer to the camera. Nothing
 * here changes which sections vanilla draws or walks. Allocation-free except when the
 * radius or world height changes. Render thread only.
 *
 * <p>Only the volume rays can plausibly reach is filled in: the sections within
 * {@link #NEAR_RADIUS} of the camera section on every axis, so the space the player is in,
 * cave included, is complete, and elsewhere only sections that reach the surface band of
 * their column ({@link #inCaptureVolume}). The band runs from {@link #SURFACE_DEPTH}
 * sections below the section holding the lowest {@code WORLD_SURFACE} top block of the
 * column and its four neighbours up to the top of the world, so cliffs, ravines and the
 * walls of a neighbouring drop stay complete. Buried sections below it are left to
 * vanilla, which compiles them once its own walk reaches them on screen.
 */
public final class OffscreenSectionSweep {

    /** Kill switch: {@code -Drtxremix.chunk.offscreenCompile=false} leaves compiles to vanilla's visible set. */
    public static final boolean ENABLED =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.chunk.offscreenCompile"));
    /** Sections the sweep inspects per frame. */
    public static final int SCAN_PER_FRAME = Math.max(64,
            Integer.getInteger("rtxremix.chunk.offscreenCompileScan", 4096));
    /** Off-screen compiles admitted per frame at most. */
    public static final int COMPILES_PER_FRAME = Math.max(1,
            Integer.getInteger("rtxremix.chunk.offscreenCompilesPerFrame", 4));
    /** Off-screen compiles are admitted only while vanilla's compile queue is shorter than this. */
    public static final int QUEUE_CAP = Math.max(1,
            Integer.getInteger("rtxremix.chunk.offscreenCompileQueueCap", 16));

    /** Sections around the camera section, Chebyshev on every axis, filled in regardless of the surface band. */
    public static final int NEAR_RADIUS = Math.max(0,
            Integer.getInteger("rtxremix.chunk.offscreenNearRadius", 2));
    /**
     * Kill switch: {@code -Drtxremix.chunk.offscreenSurfaceLimit=false} fills in every dirty
     * section of the sweep volume, buried ones included.
     */
    public static final boolean SURFACE_LIMIT =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.chunk.offscreenSurfaceLimit"));
    /** Sections below the lowest surface section of a column and its neighbours that still count as surface band. */
    public static final int SURFACE_DEPTH = Math.max(0,
            Integer.getInteger("rtxremix.chunk.offscreenSurfaceDepth", 2));
    /** {@link ColumnSurface} answer for a column whose surface is not known, such as an unloaded chunk. */
    public static final int NO_SURFACE = Integer.MIN_VALUE;

    /** The lowest top block Y over a chunk column's {@code WORLD_SURFACE} heightmap. */
    @FunctionalInterface
    public interface ColumnSurface {
        /** Lowest top block Y of the chunk column, or {@link #NO_SURFACE} if unknown. */
        int lowestTopBlockY(int chunkX, int chunkZ);
    }

    private static final int OFFSET_BIAS = 1 << 15;
    private static final AtomicInteger SCHEDULED = new AtomicInteger();
    private static final AtomicInteger SKIPPED_BURIED = new AtomicInteger();

    private int[] columns = new int[0];
    private int radius = -1;
    private int minSectionY;
    private int sectionCount;
    private int verticalSteps;
    private int cursor;
    private int centerX;
    private int centerY;
    private int centerZ;
    private boolean centered;
    private int x;
    private int y;
    private int z;
    private int generation = 1;
    private int surfaceSide;
    private int[] surfaceX = new int[0];
    private int[] surfaceZ = new int[0];
    private int[] surfaceY = new int[0];
    private int[] surfaceGeneration = new int[0];

    /**
     * Whether an inspected section should be compiled now. It must be waiting for a build
     * and its chunk loaded and lit. A section without a built mesh ({@link #holdsBuiltMesh})
     * must also hold blocks, since vanilla gives an all-air section an empty mesh without a
     * build, and have its eight neighbour columns ready, the gate vanilla applies to a first
     * build so it does not bake missing neighbours into its faces. A section with a built
     * mesh is rebuilt even if it is now all air, so its old capture is replaced rather than
     * left standing.
     */
    public static boolean wantsCompile(boolean dirty, boolean loadedLit, boolean onlyAir,
                                       boolean compiled, boolean neighboursReady) {
        return dirty && loadedLit && (compiled || (!onlyAir && neighboursReady));
    }

    /**
     * Whether a section's mesh came out of a build that may have captured geometry, so a
     * rebuild has a capture to replace. Vanilla's occlusion graph marks every all-air section
     * it walks, across the whole render distance, with the shared empty mesh without building
     * it and without clearing its rebuild flag; such a section has never been captured, and
     * counting it as built would compile every sky section above the terrain, one capture
     * each, forever behind the camera. A section a build left empty has no capture either.
     */
    public static boolean holdsBuiltMesh(boolean uncompiled, boolean emptyMesh) {
        return !uncompiled && !emptyMesh;
    }

    /** Compiles this frame may admit given vanilla's queue length. */
    public static int admissions(int queueSize, int queueCap, int perFrame) {
        if (queueSize < 0) {
            return 0;
        }
        return Math.max(0, Math.min(perFrame, queueCap - queueSize));
    }

    /**
     * Section radius, in chunks, the sweep covers: the full-detail radius plus the switch
     * hysteresis while a far zone is published, otherwise the whole render distance, and
     * never past it.
     */
    public static int sweepRadius(boolean farZoneActive, int fullDetailChunks, int viewDistanceChunks) {
        int view = Math.max(0, viewDistanceChunks);
        if (!farZoneActive) {
            return view;
        }
        return Math.min(view, Math.max(0, fullDetailChunks) + FarTerrainZone.HYSTERESIS_CHUNKS);
    }

    /** Vertical offset of the {@code step}th section visited in a column: 0, +1, -1, +2, -2, ... */
    public static int verticalOffset(int step) {
        return (step & 1) == 1 ? (step + 1) >> 1 : -(step >> 1);
    }

    /**
     * Whether a section belongs to the volume the sweep fills in: within {@code nearRadius}
     * sections of the camera section on every axis, or at or above {@code bandBottomSection},
     * the bottom of its column's surface band ({@link Integer#MIN_VALUE} for no limit).
     */
    public static boolean inCaptureVolume(int dx, int dy, int dz, int nearRadius,
                                          int sectionY, int bandBottomSection) {
        return isNear(dx, dy, dz, nearRadius) || sectionY >= bandBottomSection;
    }

    /** Whether an offset lies within a Chebyshev radius on all three axes. */
    public static boolean isNear(int dx, int dy, int dz, int nearRadius) {
        return Math.abs(dx) <= nearRadius && Math.abs(dy) <= nearRadius && Math.abs(dz) <= nearRadius;
    }

    /**
     * Bottom section of a surface band: {@code depth} sections below the section holding
     * {@code lowestTopBlockY}, or {@link Integer#MIN_VALUE}, no limit, when it is unknown.
     */
    public static int bandBottomSection(int lowestTopBlockY, int depth) {
        if (lowestTopBlockY == NO_SURFACE) {
            return Integer.MIN_VALUE;
        }
        return (lowestTopBlockY >> 4) - Math.max(0, depth);
    }

    /**
     * Bottom section of the surface band of chunk column ({@code chunkX}, {@code chunkZ}):
     * from the lowest top block of it and its four edge neighbours, each read through
     * {@code surface} at most once per sweep pass. Neighbours with no known surface are left
     * out; with none known at all the band has no limit.
     */
    public int surfaceBandBottom(int chunkX, int chunkZ, ColumnSurface surface, int depth) {
        int lowest = cachedSurface(chunkX, chunkZ, surface);
        lowest = lowestKnown(lowest, cachedSurface(chunkX + 1, chunkZ, surface));
        lowest = lowestKnown(lowest, cachedSurface(chunkX - 1, chunkZ, surface));
        lowest = lowestKnown(lowest, cachedSurface(chunkX, chunkZ + 1, surface));
        lowest = lowestKnown(lowest, cachedSurface(chunkX, chunkZ - 1, surface));
        return bandBottomSection(lowest, depth);
    }

    private static int lowestKnown(int a, int b) {
        if (a == NO_SURFACE) {
            return b;
        }
        if (b == NO_SURFACE) {
            return a;
        }
        return Math.min(a, b);
    }

    /**
     * A column's surface, read once per sweep pass. The cache is direct-mapped over a window
     * one column wider than the sweep on each side, so every column the sweep and its
     * neighbour lookups touch has its own slot; a column outside it is read uncached.
     */
    private int cachedSurface(int chunkX, int chunkZ, ColumnSurface surface) {
        int side = surfaceSide;
        if (side == 0 || Math.abs(chunkX - centerX) > radius + 1 || Math.abs(chunkZ - centerZ) > radius + 1) {
            return surface.lowestTopBlockY(chunkX, chunkZ);
        }
        int slot = Math.floorMod(chunkX, side) * side + Math.floorMod(chunkZ, side);
        if (surfaceGeneration[slot] == generation && surfaceX[slot] == chunkX && surfaceZ[slot] == chunkZ) {
            return surfaceY[slot];
        }
        int y = surface.lowestTopBlockY(chunkX, chunkZ);
        surfaceX[slot] = chunkX;
        surfaceZ[slot] = chunkZ;
        surfaceY[slot] = y;
        surfaceGeneration[slot] = generation;
        return y;
    }

    /** Column offsets within a Chebyshev radius, packed by {@link #pack}, nearest first. */
    static int[] columnOrder(int radius) {
        int side = radius * 2 + 1;
        long[] keyed = new long[side * side];
        int n = 0;
        for (int dz = -radius; dz <= radius; dz++) {
            for (int dx = -radius; dx <= radius; dx++) {
                long distance = (long) dx * dx + (long) dz * dz;
                keyed[n++] = (distance << 32) | (pack(dx, dz) & 0xFFFFFFFFL);
            }
        }
        Arrays.sort(keyed);
        int[] order = new int[n];
        for (int i = 0; i < n; i++) {
            order[i] = (int) keyed[i];
        }
        return order;
    }

    static int pack(int dx, int dz) {
        return ((dx + OFFSET_BIAS) << 16) | (dz + OFFSET_BIAS);
    }

    static int unpackX(int packed) {
        return (packed >>> 16) - OFFSET_BIAS;
    }

    static int unpackZ(int packed) {
        return (packed & 0xFFFF) - OFFSET_BIAS;
    }

    /** Applies the frame's radius and world height; a change restarts the sweep. */
    public void configure(int radiusChunks, int minSectionY, int sectionCount) {
        int r = Math.max(0, radiusChunks);
        int count = Math.max(0, sectionCount);
        if (r == radius && minSectionY == this.minSectionY && count == this.sectionCount) {
            return;
        }
        if (r != radius) {
            columns = columnOrder(r);
            radius = r;
            surfaceSide = r * 2 + 3;
            int slots = surfaceSide * surfaceSide;
            surfaceX = new int[slots];
            surfaceZ = new int[slots];
            surfaceY = new int[slots];
            surfaceGeneration = new int[slots];
        }
        this.minSectionY = minSectionY;
        this.sectionCount = count;
        verticalSteps = count == 0 ? 0 : count * 2 - 1;
        restart();
    }

    private void restart() {
        cursor = 0;
        // Surfaces are re-read every pass, so a dug or built surface reaches the band.
        generation++;
        if (generation == 0) {
            generation = 1;
            Arrays.fill(surfaceGeneration, 0);
        }
    }

    /** Moves the sweep's centre; a different camera section restarts it nearest first. */
    public void recenter(int sectionX, int sectionY, int sectionZ) {
        if (centered && sectionX == centerX && sectionY == centerY && sectionZ == centerZ) {
            return;
        }
        centerX = sectionX;
        centerY = sectionY;
        centerZ = sectionZ;
        centered = true;
        restart();
    }

    /** Positions in one full sweep, out-of-world steps included. */
    public int length() {
        return columns.length * verticalSteps;
    }

    /**
     * Moves the cursor one position, wrapping at the end of a sweep. Returns whether that
     * position is inside the world; when it is, {@link #x()}, {@link #y()} and {@link #z()}
     * name it.
     */
    public boolean advance() {
        int total = length();
        if (total == 0 || !centered) {
            return false;
        }
        if (cursor >= total) {
            restart();
        }
        int position = cursor++;
        int column = columns[position / verticalSteps];
        // The camera may be above or below the world; walk outward from its nearest section Y.
        int baseY = Math.max(minSectionY, Math.min(minSectionY + sectionCount - 1, centerY));
        int sy = baseY + verticalOffset(position % verticalSteps);
        if (sy < minSectionY || sy >= minSectionY + sectionCount) {
            return false;
        }
        x = centerX + unpackX(column);
        y = sy;
        z = centerZ + unpackZ(column);
        return true;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** The camera section the sweep is centred on. */
    public int centerX() {
        return centerX;
    }

    public int centerY() {
        return centerY;
    }

    public int centerZ() {
        return centerZ;
    }

    /** Records compiles admitted this frame, for the per-frame terrain counters. */
    public static void recordScheduled(int count) {
        if (count > 0) {
            SCHEDULED.addAndGet(count);
        }
    }

    /** Records dirty sections passed over this frame because they lie below their surface band. */
    public static void recordSkippedBuried(int count) {
        if (count > 0) {
            SKIPPED_BURIED.addAndGet(count);
        }
    }

    /** Returns and resets the count of dirty sections passed over as buried. */
    public static int drainSkippedBuried() {
        return SKIPPED_BURIED.getAndSet(0);
    }

    /** Returns and resets the admitted compile count. */
    public static int drainScheduled() {
        return SCHEDULED.getAndSet(0);
    }
}
