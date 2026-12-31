/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

/**
 * Face-to-face connectivity of one 16x16x16 section, the same relation vanilla's
 * {@code VisGraph} stores in a section's {@code VisibilitySet}: two faces are
 * connected when one component of non-opaque cells touches both. It is derived
 * from the captured opacity bitmap, so it needs no extra capture data and agrees
 * with the per-face openness masks built from the same bitmap.
 *
 * <p>The result packs a 6x6 relation into 36 bits: bit {@code a * 6 + b} is set
 * when face {@code a} reaches face {@code b}; bit {@code a * 6 + a} means face
 * {@code a} is open at all. Face order matches {@link TerrainState.SectionEntry}'s
 * masks: top, bottom, east, west, south, north.
 *
 * <p>Instances own reusable scratch buffers and are not thread safe.
 */
public final class SectionFaceConnectivity {

    public static final int FACE_TOP = 0;
    public static final int FACE_BOTTOM = 1;
    public static final int FACE_EAST = 2;
    public static final int FACE_WEST = 3;
    public static final int FACE_SOUTH = 4;
    public static final int FACE_NORTH = 5;
    public static final int ALL_FACES = 0x3F;

    /** Every face reaches every face: an empty or unknown section. */
    public static final long ALL = (1L << 36) - 1;
    /** No face is open: a solid section. */
    public static final long NONE = 0L;

    private final long[] visited = new long[64];
    private final int[] queue = new int[4096];

    /** Faces reachable after entering through {@code face}. */
    public static int exits(long connectivity, int face) {
        return (int) ((connectivity >>> (face * 6)) & ALL_FACES);
    }

    /** The face on the other side of a section boundary. */
    public static int opposite(int face) {
        return face ^ 1;
    }

    /**
     * Computes the relation for an opacity bitmap (bit {@code (y << 8) | (z << 4) | x}
     * set for an opaque cube). A null bitmap is unknown and treated as empty.
     */
    public long compute(long[] opacity) {
        if (opacity == null) return ALL;
        boolean allOpaque = true;
        boolean allClear = true;
        for (long word : opacity) {
            if (word != -1L) allOpaque = false;
            if (word != 0L) allClear = false;
        }
        if (allOpaque) return NONE;
        if (allClear) return ALL;

        long[] seen = visited;
        System.arraycopy(opacity, 0, seen, 0, 64);
        long result = 0L;
        for (int y = 0; y < 16; y++) {
            boolean yEdge = y == 0 || y == 15;
            for (int z = 0; z < 16; z++) {
                boolean zEdge = z == 0 || z == 15;
                for (int x = 0; x < 16; x++) {
                    // Interior components touch no face and add nothing.
                    if (!yEdge && !zEdge && x != 0 && x != 15) continue;
                    int cell = (y << 8) | (z << 4) | x;
                    if ((seen[cell >> 6] & (1L << (cell & 63))) != 0) continue;
                    result |= pairs(flood(seen, cell));
                }
            }
        }
        return result;
    }

    /** Floods one component from {@code start}, marking it seen; returns the faces it touches. */
    private int flood(long[] seen, int start) {
        int[] q = queue;
        int head = 0;
        int tail = 0;
        seen[start >> 6] |= 1L << (start & 63);
        q[tail++] = start;
        int faces = 0;
        while (head < tail) {
            int cell = q[head++];
            int x = cell & 15;
            int z = (cell >> 4) & 15;
            int y = (cell >> 8) & 15;
            if (y == 15) faces |= 1 << FACE_TOP;
            if (y == 0) faces |= 1 << FACE_BOTTOM;
            if (x == 15) faces |= 1 << FACE_EAST;
            if (x == 0) faces |= 1 << FACE_WEST;
            if (z == 15) faces |= 1 << FACE_SOUTH;
            if (z == 0) faces |= 1 << FACE_NORTH;
            if (x < 15) tail = visit(seen, q, tail, cell + 1);
            if (x > 0) tail = visit(seen, q, tail, cell - 1);
            if (z < 15) tail = visit(seen, q, tail, cell + 16);
            if (z > 0) tail = visit(seen, q, tail, cell - 16);
            if (y < 15) tail = visit(seen, q, tail, cell + 256);
            if (y > 0) tail = visit(seen, q, tail, cell - 256);
        }
        return faces;
    }

    private static int visit(long[] seen, int[] q, int tail, int cell) {
        long bit = 1L << (cell & 63);
        int word = cell >> 6;
        if ((seen[word] & bit) != 0) return tail;
        seen[word] |= bit;
        q[tail] = cell;
        return tail + 1;
    }

    private static long pairs(int faces) {
        long result = 0L;
        for (int a = 0; a < 6; a++) {
            if ((faces & (1 << a)) != 0) {
                result |= ((long) faces) << (a * 6);
            }
        }
        return result;
    }
}
