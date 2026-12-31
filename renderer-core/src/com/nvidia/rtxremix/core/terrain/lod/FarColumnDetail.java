/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

/**
 * What a far column (far LOD or extended horizon) keeps at its distance from
 * the camera, as bit flags a mesh is built with and re-built on when they
 * change.
 *
 * <p>{@link #CANOPY}: the thin tree layer is dropped once the whole column
 * lies past the distance fade's start. The fade blends each primary hit
 * toward the sky by its own distance, so a raised canopy in the fade band is
 * seen against ground further out and further faded, and its dark leaves read
 * as grey blobs floating in the haze; without it the column's ground (filled
 * in under the trees) fades like any other ground. Dropping it also saves the
 * canopy's triangles where they could not be seen clearly anyway.
 *
 * <p>{@link #RIPPLED_WATER}: water keeps the animated normal-map material.
 * Only when {@code -Drtxremix.flatFarWater=true} opts in does water past
 * {@link #FLAT_WATER_BLOCKS} take the flat water material instead, which
 * avoids the ripple tile aliasing into a grid there. It is off by default:
 * a Remix translucent material has no roughness of its own, so without the
 * normal map the surface is a perfect mirror; at the grazing angles of far
 * water it reflects the bright horizon and the far shore upside down, and an
 * inland lake reads as a pale hole under floating land.
 *
 * <p>Distances are planar, from the nearest point of the camera's chunk to
 * the nearest point of the column, so a decision holds for any camera
 * position inside its chunk and is re-taken only when the camera chunk or
 * the fade changes.
 */
public final class FarColumnDetail {
    public static final int CANOPY = 1;
    public static final int RIPPLED_WATER = 2;
    public static final int ALL = CANOPY | RIPPLED_WATER;

    /** Past this many blocks far water is flat; 32 chunks, vanilla's largest render distance. */
    public static final float FLAT_WATER_BLOCKS = 512f;

    /** Kill switch: {@code -Drtxremix.farCanopyFade=false} keeps the canopy at every distance. */
    public static final boolean CANOPY_FADE =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.farCanopyFade"));
    /**
     * Opt-in: {@code -Drtxremix.flatFarWater=true} draws water past
     * {@link #FLAT_WATER_BLOCKS} without its normal map. Off by default, since
     * that water is a perfect mirror (see the class comment).
     */
    public static final boolean FLAT_FAR_WATER = flatFarWaterEnabled(System.getProperty("rtxremix.flatFarWater"));

    /** Whether the {@code rtxremix.flatFarWater} property value turns flat far water on: only {@code true}. */
    static boolean flatFarWaterEnabled(String property) {
        return "true".equalsIgnoreCase(property == null ? null : property.trim());
    }

    /**
     * The {@code flatWaterBlocks} argument of {@link #flags}: {@link #FLAT_WATER_BLOCKS}
     * when flat far water is on, otherwise infinite, keeping rippled water everywhere.
     */
    public static float flatWaterCutoffBlocks(boolean flatFarWater) {
        return flatFarWater ? FLAT_WATER_BLOCKS : Float.POSITIVE_INFINITY;
    }

    /** {@link #flatWaterCutoffBlocks(boolean)} for this process's setting. */
    public static float flatWaterCutoffBlocks() {
        return flatWaterCutoffBlocks(FLAT_FAR_WATER);
    }

    private FarColumnDetail() {
    }

    /**
     * Least planar distance in blocks between any point of the camera's chunk
     * and any point of the column {@code (dx, dz)} chunks away from it.
     */
    public static float nearestBlocks(int dxChunks, int dzChunks) {
        long ax = Math.max(0L, Math.abs((long) dxChunks) - 1L);
        long az = Math.max(0L, Math.abs((long) dzChunks) - 1L);
        return (float) (16.0 * Math.sqrt((double) (ax * ax + az * az)));
    }

    /**
     * The detail flags of the column {@code (dx, dz)} chunks from the camera's
     * chunk. {@code canopyCutoffBlocks} is the fade start; infinite or NaN
     * keeps the canopy. {@code flatWaterBlocks} likewise for rippled water.
     */
    public static int flags(int dxChunks, int dzChunks, float canopyCutoffBlocks, float flatWaterBlocks) {
        float distance = nearestBlocks(dxChunks, dzChunks);
        int flags = 0;
        if (!(distance >= canopyCutoffBlocks)) flags |= CANOPY;
        if (!(distance >= flatWaterBlocks)) flags |= RIPPLED_WATER;
        return flags;
    }
}
