/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

/**
 * Which columns the extended horizon covers and at what resolution.
 * Distances are Chebyshev chunk distances from the camera's chunk, as for the
 * far-terrain zone.
 *
 * <p>The horizon reaches out to its radius and starts just inside Minecraft's
 * render distance: columns there are prepared hidden, so one that unloads as
 * the camera moves is replaced without a gap, and columns inside the render
 * distance that Minecraft never loads (the corners its round loading area
 * leaves) are filled. A loaded column that is showing always wins.
 */
public final class HorizonRings {
    /** Largest radius the setting allows. */
    public static final int MAX_RADIUS_CHUNKS = 128;
    public static final int DEFAULT_RADIUS_CHUNKS = 64;
    /** Chunks inside the render distance prepared ahead of unloads. */
    public static final int PREPARE_INSIDE_CHUNKS = 2;
    /** Chunks past the radius a prepared column survives, so the edge does not thrash. */
    public static final int RELEASE_HYSTERESIS_CHUNKS = 1;

    private HorizonRings() {
    }

    /**
     * The radius in use: 0 is off; otherwise the setting, never inside the
     * render distance and never past {@link #MAX_RADIUS_CHUNKS}.
     */
    public static int effectiveRadius(int settingChunks, int viewDistanceChunks) {
        if (settingChunks <= 0) return 0;
        int radius = Math.max(settingChunks, viewDistanceChunks);
        return Math.min(MAX_RADIUS_CHUNKS, radius);
    }

    /**
     * Innermost distance the horizon prepares: a little inside the render
     * distance, but clear of full detail and its switch hysteresis, and never
     * past the first unloaded ring.
     */
    public static int innerDistance(int viewDistanceChunks, int fullDetailChunks) {
        int inner = Math.max(fullDetailChunks + 2, viewDistanceChunks - PREPARE_INSIDE_CHUNKS);
        return Math.min(viewDistanceChunks + 1, inner);
    }

    /** Whether a column at this distance is one the horizon wants. */
    public static boolean wanted(int distance, int innerDistance, int radius) {
        return radius > 0 && distance >= innerDistance && distance <= radius;
    }

    /**
     * Whether the column at offset {@code (dx, dz)} from the camera's chunk is
     * one the horizon wants: within the radius, clear of full detail and its
     * hysteresis, and either in the prepared band just inside the render
     * distance or outside the circle Minecraft surely loads. Minecraft loads a
     * round area, so the corners of the render distance's square are never
     * loaded; without this they showed the sky.
     */
    public static boolean wantedAt(int dx, int dz, int viewDistanceChunks, int fullDetailChunks,
                                   int radius) {
        int distance = Math.max(Math.abs(dx), Math.abs(dz));
        if (radius <= 0 || distance > radius || distance < fullDetailChunks + 2) return false;
        return distance >= innerDistance(viewDistanceChunks, fullDetailChunks)
                || !surelyLoaded(dx, dz, viewDistanceChunks - PREPARE_INSIDE_CHUNKS);
    }

    /** Whether a prepared column at offset {@code (dx, dz)} is released; never one {@link #wantedAt} wants. */
    public static boolean releasedAt(int dx, int dz, int viewDistanceChunks, int fullDetailChunks,
                                     int radius) {
        int distance = Math.max(Math.abs(dx), Math.abs(dz));
        if (radius <= 0 || distance > radius + RELEASE_HYSTERESIS_CHUNKS
                || distance < fullDetailChunks + 2 - RELEASE_HYSTERESIS_CHUNKS) {
            return true;
        }
        return distance < innerDistance(viewDistanceChunks, fullDetailChunks) - RELEASE_HYSTERESIS_CHUNKS
                && surelyLoaded(dx, dz,
                        viewDistanceChunks - PREPARE_INSIDE_CHUNKS - RELEASE_HYSTERESIS_CHUNKS);
    }

    /** The nearest ring that can hold a column {@link #wantedAt} wants. */
    public static int firstWantedRing(int viewDistanceChunks, int fullDetailChunks) {
        int circle = Math.max(0, viewDistanceChunks - PREPARE_INSIDE_CHUNKS);
        // The circle's nearest unloaded corner column sits at about r / sqrt(2) on both axes.
        int corner = (int) Math.floor(circle / Math.sqrt(2.0));
        return Math.max(fullDetailChunks + 2,
                Math.min(innerDistance(viewDistanceChunks, fullDetailChunks), corner));
    }

    /**
     * Whether a column is inside the circle of radius {@code circle} chunks,
     * which Minecraft's round loading area (radius the render distance, measured
     * from the camera chunk's edges) always contains.
     */
    static boolean surelyLoaded(int dx, int dz, int circle) {
        if (circle <= 0) return false;
        long d = (long) dx * dx + (long) dz * dz;
        return d < (long) circle * circle;
    }

    /** Whether a prepared column at this distance is released. */
    public static boolean released(int distance, int innerDistance, int radius) {
        return radius <= 0
                || distance > radius + RELEASE_HYSTERESIS_CHUNKS
                || distance < innerDistance - RELEASE_HYSTERESIS_CHUNKS;
    }

    /**
     * Mesh downsample by distance past full detail: block resolution for the
     * first 32 chunks, then 2, and 4 past 64.
     */
    public static int downsample(int distance, int fullDetailChunks) {
        int beyond = distance - fullDetailChunks;
        if (beyond > 64) return 4;
        if (beyond > 32) return 2;
        return 1;
    }

    /**
     * The ring where the horizon stops being whole: the first ring, out to
     * {@code radius}, in which more than an eighth of its {@code 8r} columns
     * have no data (never saved or seen), or {@code radius} when none. The
     * distance fade follows it, so where the known world ends the horizon has
     * faded into the haze rather than stopping at a stepped chunk edge; a few
     * scattered holes do not pull it in.
     *
     * @param missingPerRing columns with no data by ring; rings past its end count as whole
     */
    public static int coveredRadius(int[] missingPerRing, int radius) {
        for (int r = 1; r <= radius && r < missingPerRing.length; r++) {
            if ((long) missingPerRing[r] * 8L > 8L * r) return r;
        }
        return Math.max(0, radius);
    }

    public static int distance(int cx, int cz, int cameraCx, int cameraCz) {
        return Math.max(Math.abs(cx - cameraCx), Math.abs(cz - cameraCz));
    }

    /**
     * Walks the columns of a square annulus nearest ring first, without
     * allocating: {@link #reset}, then {@link #next} until it returns false,
     * reading {@link #cx()} and {@link #cz()} after each true.
     */
    public static final class RingCursor {
        private int centerX;
        private int centerZ;
        private int maxRing;
        private int ring;
        private int index;
        private int cx;
        private int cz;
        private boolean done = true;

        /** Starts at {@code minRing} (0 is the centre column) and ends after {@code maxRing}. */
        public void reset(int centerCx, int centerCz, int minRing, int maxRing) {
            this.centerX = centerCx;
            this.centerZ = centerCz;
            this.maxRing = maxRing;
            this.ring = Math.max(0, minRing);
            this.index = 0;
            this.done = ring > maxRing;
        }

        public boolean isDone() {
            return done;
        }

        /** Rings fully walked so far; the cursor is inside ring {@code ring()}. */
        public int ring() {
            return ring;
        }

        public boolean next() {
            if (done) return false;
            if (ring == 0) {
                cx = centerX;
                cz = centerZ;
                ring = 1;
                index = 0;
                if (ring > maxRing) done = true;
                return true;
            }
            int side = ring * 2;
            // Four edges of 2r cells each, clockwise from the north-west corner.
            int edge = index / side;
            int offset = index % side;
            switch (edge) {
                case 0 -> { cx = centerX - ring + offset; cz = centerZ - ring; }
                case 1 -> { cx = centerX + ring; cz = centerZ - ring + offset; }
                case 2 -> { cx = centerX + ring - offset; cz = centerZ + ring; }
                default -> { cx = centerX - ring; cz = centerZ + ring - offset; }
            }
            index++;
            if (index >= side * 4) {
                ring++;
                index = 0;
                if (ring > maxRing) done = true;
            }
            return true;
        }

        public int cx() {
            return cx;
        }

        public int cz() {
            return cz;
        }
    }
}
