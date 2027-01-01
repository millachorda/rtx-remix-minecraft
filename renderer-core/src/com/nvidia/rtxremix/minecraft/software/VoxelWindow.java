/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.util.Arrays;
import java.util.function.IntConsumer;

/**
 * The cube of sections kept around the camera. Each section has a fixed slot, its coordinates
 * modulo the window size, so moving replaces only the sections that left. Render thread only.
 */
public final class VoxelWindow {
    /** Sections per edge; a power of two, since the shader wraps coordinates with a mask. */
    public static final int EDGE = 16;
    public static final int SLOTS = EDGE * EDGE * EDGE;
    /** Sections the camera may leave the centre by before the window follows. */
    private static final int SLACK = 1;

    /** Slot offsets from the window's corner, nearest to its centre first. */
    private static final int[] NEAREST_FIRST = nearestFirst();

    private int originX;
    private int originY;
    private int originZ;
    private boolean placed;
    private final boolean[] dirty = new boolean[SLOTS];
    private int dirtyCount;
    private int cursor;

    /** Forgets every section, for a new world or changed materials. */
    public void reset() {
        placed = false;
        Arrays.fill(dirty, false);
        dirtyCount = 0;
    }

    /**
     * Follows the camera.
     *
     * @param replaced receives each slot that now stands for another section and must be emptied
     * @return whether the window moved
     */
    public boolean follow(int cameraX, int cameraY, int cameraZ, IntConsumer replaced) {
        int half = EDGE / 2;
        if (placed && Math.abs(cameraX - originX - half) <= SLACK && Math.abs(cameraY - originY - half) <= SLACK
                && Math.abs(cameraZ - originZ - half) <= SLACK) {
            return false;
        }
        int oldX = originX;
        int oldY = originY;
        int oldZ = originZ;
        boolean had = placed;
        originX = cameraX - half;
        originY = cameraY - half;
        originZ = cameraZ - half;
        placed = true;
        cursor = 0;
        for (int i = 0; i < SLOTS; i++) {
            int x = originX + i % EDGE;
            int y = originY + i / EDGE % EDGE;
            int z = originZ + i / EDGE / EDGE;
            boolean kept = had && x >= oldX && x < oldX + EDGE && y >= oldY && y < oldY + EDGE
                    && z >= oldZ && z < oldZ + EDGE;
            if (!kept) {
                int slot = slot(x, y, z);
                replaced.accept(slot);
                mark(slot);
            }
        }
        return true;
    }

    /** Asks for a section to be read again; ignored outside the window. */
    public void markDirty(int x, int y, int z) {
        if (contains(x, y, z)) {
            mark(slot(x, y, z));
            cursor = 0;
        }
    }

    private void mark(int slot) {
        if (!dirty[slot]) {
            dirty[slot] = true;
            dirtyCount++;
        }
    }

    /** Takes the dirty section nearest the centre, as its slot, or -1. */
    public int takeDirty() {
        if (dirtyCount == 0) {
            return -1;
        }
        for (; cursor < SLOTS; cursor++) {
            int offset = NEAREST_FIRST[cursor];
            int slot = slot(originX + offset % EDGE, originY + offset / EDGE % EDGE, originZ + offset / EDGE / EDGE);
            if (dirty[slot]) {
                dirty[slot] = false;
                dirtyCount--;
                return slot;
            }
        }
        return -1;
    }

    public boolean contains(int x, int y, int z) {
        return placed && x >= originX && x < originX + EDGE && y >= originY && y < originY + EDGE
                && z >= originZ && z < originZ + EDGE;
    }

    public static int slot(int x, int y, int z) {
        int mask = EDGE - 1;
        return (x & mask) + EDGE * ((y & mask) + EDGE * (z & mask));
    }

    public int sectionX(int slot) {
        return originX + (slot % EDGE - originX & EDGE - 1);
    }

    public int sectionY(int slot) {
        return originY + (slot / EDGE % EDGE - originY & EDGE - 1);
    }

    public int sectionZ(int slot) {
        return originZ + (slot / EDGE / EDGE - originZ & EDGE - 1);
    }

    public int originX() {
        return originX;
    }

    public int originY() {
        return originY;
    }

    public int originZ() {
        return originZ;
    }

    public int dirtyCount() {
        return dirtyCount;
    }

    private static int[] nearestFirst() {
        // Distance in the high bits, offset in the low twelve.
        long[] keys = new long[SLOTS];
        for (int i = 0; i < SLOTS; i++) {
            int dx = 2 * (i % EDGE) - EDGE;
            int dy = 2 * (i / EDGE % EDGE) - EDGE;
            int dz = 2 * (i / EDGE / EDGE) - EDGE;
            keys[i] = (long) (dx * dx + dy * dy + dz * dz) << 12 | i;
        }
        Arrays.sort(keys);
        int[] order = new int[SLOTS];
        for (int i = 0; i < SLOTS; i++) {
            order[i] = (int) (keys[i] & SLOTS - 1);
        }
        return order;
    }
}
