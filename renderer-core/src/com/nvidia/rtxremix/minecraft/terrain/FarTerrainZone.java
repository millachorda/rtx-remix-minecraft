/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

/**
 * The two terrain zones: full detail within the full-detail radius, a
 * simplified surface mesh beyond it out to Minecraft's render distance.
 * Distances are Chebyshev chunk distances from the camera's chunk, the metric
 * the light cull already uses.
 *
 * <p>A column switches to the far mesh only once it is more than
 * {@link #HYSTERESIS_CHUNKS} beyond the radius and back to full detail as soon
 * as it is inside it, so walking along the boundary does not thrash.
 *
 * <p>The published camera chunk and radius are also read off the render thread
 * by entity and block-entity capture, which skip anything in the far zone.
 */
public final class FarTerrainZone {

    /** Kill switch: {@code -Drtxremix.farTerrainLod=false} keeps every column at full detail. */
    public static final boolean AVAILABLE =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.farTerrainLod"));
    public static final int DEFAULT_FULL_DETAIL_CHUNKS = 8;
    public static final int MIN_FULL_DETAIL_CHUNKS = 4;
    public static final int MAX_FULL_DETAIL_CHUNKS = 32;
    public static final int HYSTERESIS_CHUNKS = 1;

    private static volatile boolean active;
    private static volatile int cameraChunkX;
    private static volatile int cameraChunkZ;
    private static volatile int fullDetailChunks = Integer.MAX_VALUE;

    private FarTerrainZone() {}

    /**
     * The radius the zones use: the setting clamped to its range and to the render
     * distance. At or beyond the render distance there is no far zone.
     */
    public static int effectiveFullDetailChunks(int settingChunks, int viewDistanceChunks) {
        int clamped = Math.max(MIN_FULL_DETAIL_CHUNKS, Math.min(MAX_FULL_DETAIL_CHUNKS, settingChunks));
        return Math.min(clamped, Math.max(0, viewDistanceChunks));
    }

    /** Whether the far zone exists at all for this radius and render distance. */
    public static boolean hasFarZone(boolean enabled, int fullDetailChunks, int viewDistanceChunks) {
        return enabled && fullDetailChunks < viewDistanceChunks;
    }

    /**
     * Whether a column at {@code distanceChunks} should show its far mesh, given
     * what it shows now.
     */
    public static boolean wantsFarMesh(boolean showingFarMesh, int distanceChunks, int fullDetailChunks) {
        return showingFarMesh
                ? distanceChunks > fullDetailChunks
                : distanceChunks > fullDetailChunks + HYSTERESIS_CHUNKS;
    }

    /** Whether a column first seen at this distance starts in the far zone. */
    public static boolean startsFar(int distanceChunks, int fullDetailChunks) {
        return distanceChunks > fullDetailChunks;
    }

    public static int distanceChunks(int cx, int cz, int cameraCx, int cameraCz) {
        return Math.max(Math.abs(cx - cameraCx), Math.abs(cz - cameraCz));
    }

    /** Publishes the frame's zone for capture on other threads. */
    static void publish(boolean farZoneActive, int cameraCx, int cameraCz, int fullChunks) {
        cameraChunkX = cameraCx;
        cameraChunkZ = cameraCz;
        fullDetailChunks = fullChunks;
        active = farZoneActive;
    }

    /** Whether the published frame has a far zone. */
    public static boolean isActive() {
        return active;
    }

    /** The published full-detail radius, in chunks; meaningful only while {@link #isActive()}. */
    public static int publishedFullDetailChunks() {
        return fullDetailChunks;
    }

    /**
     * Whether a block position lies beyond the full-detail radius, so its
     * entities and block entities are left out of the scene.
     */
    public static boolean isBeyondFullDetail(double blockX, double blockZ) {
        if (!active) return false;
        int cx = (int) Math.floor(blockX) >> 4;
        int cz = (int) Math.floor(blockZ) >> 4;
        return distanceChunks(cx, cz, cameraChunkX, cameraChunkZ) > fullDetailChunks;
    }
}
