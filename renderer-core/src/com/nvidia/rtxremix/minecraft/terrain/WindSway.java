/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.Transform;
import com.nvidia.rtxremix.core.terrain.TerrainSectionSnapshot;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionMeshData;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

/**
 * Wind in leaves and plants near the camera.
 *
 * <p>Quads the capture marked {@link DirectQuadWriter#FLAG_SWAY} and that stand
 * under the open sky ({@link #roofs}) are meshed into small clusters of their own
 * ({@link BlockMeshBuilder}), and the wind moves each by its instance transform
 * alone: no mesh or acceleration structure is ever rebuilt for it. Skinning would
 * bend them better, but the GPU-resident scene draws skinned meshes unposed.
 *
 * <p>A cluster of leaves follows the wind's slope across it, so it meets the next
 * one without a visible seam. A cluster of plants holds those rooted at one height
 * in one patch and shears about that height, so roots stay put and tips move most;
 * the plants of a patch are dealt into {@link #DEALS} clusters that lean a little
 * differently, so a meadow does not move as one sheet.
 *
 * <p>The motion is a function of world position and time: broad gusts travelling
 * downwind over a fast, small flutter. It is always continuous, and still where
 * the strength is zero.
 */
public final class WindSway {

    /** {@code world.wind} setting values. */
    public static final int OFF = 0;
    public static final int LOW = 1;
    public static final int HIGH = 2;
    public static final int DEFAULT_MODE = LOW;

    /** Quads the wind leaves alone, in {@link #cluster}. */
    static final int STILL = 0;
    private static final int LEAVES = 1;
    private static final int VINES = 2;
    private static final int PLANTS = 3;
    private static final int CELL = 8;
    private static final int DEALS = 2;

    /** Furthest leaves, vines and the tip of a one-block plant move at full strength, in blocks. */
    static final float LEAF_REACH = 0.12f;
    static final float VINE_REACH = 0.05f;
    static final float PLANT_REACH = 0.22f;
    /** Strength on a clear day, in rain, and in a thunderstorm. */
    static final float CALM = 0.35f;
    static final float RAIN = 0.70f;
    static final float THUNDER = 1.0f;

    private static final double DOWNWIND_X = 0.8;
    private static final double DOWNWIND_Z = 0.6;
    private static final double MAX_STEP_SECONDS = 0.25;

    /** Keeps the root heights of a deep world positive in the cluster number. */
    private static final int ROOT_BIAS = 4096;
    private static final float MIN_UP_NORMAL = 0.7f;
    private static final int NOT_A_ROOF = DirectQuadWriter.FLAG_CANOPY | DirectQuadWriter.FLAG_SWAY;

    private static volatile int mode = DEFAULT_MODE;

    private final float[] here = new float[2];
    private final float[] east = new float[2];
    private final float[] south = new float[2];
    private double seconds;
    private float strength = CALM;

    public static int getMode() {
        return mode;
    }

    public static void setMode(int value) {
        mode = Math.max(OFF, Math.min(HIGH, value));
    }

    /** How far from the camera plants move, in blocks; 0 when the wind is off. */
    static int radiusBlocks(int mode) {
        return mode == OFF ? 0 : mode == LOW ? 24 : 48;
    }

    /** Wind strength for vanilla's rain and thunder gradients. */
    static float targetStrength(float rain, float thunder) {
        float wet = CALM + (RAIN - CALM) * clamp01(rain);
        return wet + (THUNDER - wet) * clamp01(thunder) * clamp01(rain);
    }

    /** Advances the wind by one frame. */
    void advance(double deltaSeconds, float rain, float thunder) {
        double step = Math.max(0.0, Math.min(MAX_STEP_SECONDS, deltaSeconds));
        seconds += step;
        float target = targetStrength(rain, thunder);
        strength += (target - strength) * (float) (1.0 - Math.exp(-step));
    }

    float strength() {
        return strength;
    }

    /** 0 to 1: the gust passing {@code (x, z)} now. Gusts move downwind at about nine blocks a second. */
    static double gust(double x, double z, double seconds) {
        double along = x * DOWNWIND_X + z * DOWNWIND_Z;
        double across = z * DOWNWIND_X - x * DOWNWIND_Z;
        double bend = 0.7 * Math.sin(across * 0.05 + seconds * 0.11);
        double wave = 0.5 + 0.3 * Math.sin(along * 0.10 - seconds * 0.90 + bend)
                + 0.2 * Math.sin(along * 0.037 - seconds * 0.33 + 1.3);
        return wave * wave * (3.0 - 2.0 * wave);
    }

    /** Horizontal lean at {@code (x, z)} as a share of the full reach, in -1 to 1 on each axis. */
    static void lean(double x, double z, double seconds, float strength, float[] out) {
        double gust = gust(x, z, seconds);
        double along = (0.12 + 0.68 * gust)
                + (0.05 + 0.15 * gust) * Math.sin(seconds * 2.9 + x * 0.16 + z * 0.12);
        double across = (0.06 + 0.16 * gust) * Math.sin(seconds * 2.1 - x * 0.11 + z * 0.18);
        out[0] = (float) (strength * (along * DOWNWIND_X - across * DOWNWIND_Z));
        out[1] = (float) (strength * (along * DOWNWIND_Z + across * DOWNWIND_X));
    }

    /**
     * Writes the transform of a cluster in the column whose corner is block
     * {@code (blockX, blockZ)}: its place relative to {@code origin}, like every
     * other terrain page, moved by the wind now.
     */
    void pose(int cluster, int blockX, int blockZ, RenderOrigin origin, Transform out) {
        int kind = cluster & 3;
        double x = blockX + ((cluster >> 2 & 1) + 0.5) * CELL;
        double z = blockZ + ((cluster >> 3 & 1) + 0.5) * CELL;
        float[] m = out.matrix;
        out.setIdentity();
        if (kind == PLANTS) {
            // Each deal stands a few blocks aside in the wind.
            int deal = cluster >> 4 & 1;
            lean(x + deal * 2.6, z - deal * 3.1, seconds, strength, here);
            float root = (cluster >> 5) - ROOT_BIAS;
            float shearX = here[0] * PLANT_REACH;
            float shearZ = here[1] * PLANT_REACH;
            // A stem keeps its length: leaning over also lowers the tip.
            float shrink = 0.5f * (shearX * shearX + shearZ * shearZ);
            m[1] = shearX;
            m[9] = shearZ;
            m[5] = 1f - shrink;
            out.setTranslation(origin.relativeX(blockX) - shearX * root, origin.relativeY(0.0) + shrink * root,
                    origin.relativeZ(blockZ) - shearZ * root);
            return;
        }
        float reach = kind == LEAVES ? LEAF_REACH : VINE_REACH;
        lean(x, z, seconds, strength, here);
        lean(x + 1, z, seconds, strength, east);
        lean(x, z + 1, seconds, strength, south);
        float xx = (east[0] - here[0]) * reach;
        float xz = (south[0] - here[0]) * reach;
        float zx = (east[1] - here[1]) * reach;
        float zz = (south[1] - here[1]) * reach;
        float localX = (float) (x - blockX);
        float localZ = (float) (z - blockZ);
        m[0] = 1f + xx;
        m[2] = xz;
        m[8] = zx;
        m[10] = 1f + zz;
        out.setTranslation(origin.relativeX(blockX) + here[0] * reach - xx * localX - xz * localZ,
                origin.relativeY(0.0), origin.relativeZ(blockZ) + here[1] * reach - zx * localX - zz * localZ);
    }

    /**
     * The highest ground, floor or roof over each block column, by {@code z * 16 + x}:
     * plants with one above them are underground or indoors, and stay still. Trees
     * are not roofs. Taken from the captured geometry because the build workers may
     * not read the client's light.
     */
    static float[] roofs(List<TerrainSectionSnapshot> sections) {
        float[] roofs = new float[256];
        Arrays.fill(roofs, Float.NEGATIVE_INFINITY);
        for (TerrainSectionSnapshot section : sections) {
            if (!(section.data() instanceof SectionMeshData)) continue;
            for (SectionMeshData.Surface surface : ((SectionMeshData) section.data()).surfaces()) {
                ByteBuffer in = surface.vertexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
                for (int v = 0; v + 4 <= surface.vertexCount(); v += 4) {
                    int base = v * HardcodedVertex.STRIDE;
                    if (in.getFloat(base + 16) < MIN_UP_NORMAL || (in.getInt(base
                            + DirectQuadWriter.VERTEX_FLAGS_OFFSET) & NOT_A_ROOF) != 0) {
                        continue;
                    }
                    int column = column(in, base);
                    roofs[column] = Math.max(roofs[column], in.getFloat(base + 4) + section.yOff());
                }
            }
        }
        return roofs;
    }

    /**
     * The cluster of the quad at byte {@code base} of a section's vertices, or
     * {@link #STILL}. Holds what {@link #pose} needs: the kind, the patch, and for
     * plants the deal and the height they are rooted at.
     */
    static int cluster(ByteBuffer vertices, int base, int yOff, float[] roofs) {
        int flags = vertices.getInt(base + DirectQuadWriter.VERTEX_FLAGS_OFFSET);
        if ((flags & DirectQuadWriter.FLAG_SWAY) == 0) return STILL;
        int column = column(vertices, base);
        int blockY = (int) DirectQuadWriter.swayBlockY(flags, vertices.getFloat(base + 4)) + yOff;
        if (roofs[column] > blockY + 1f) return STILL;
        int x = column & 15;
        int z = column >> 4;
        int patch = (x / CELL) << 2 | (z / CELL) << 3;
        if ((flags & DirectQuadWriter.FLAG_SWAY_FAINT) != 0) return patch | VINES;
        if ((flags & DirectQuadWriter.FLAG_SWAY_ROOTED) == 0) return patch | LEAVES;
        boolean farHalf = (flags & DirectQuadWriter.FLAG_SWAY_FAR_HALF) != 0;
        int root = (flags & DirectQuadWriter.FLAG_SWAY_HANGS) != 0 ? blockY + 1 : farHalf ? blockY - 1 : blockY;
        int deal = (x * 7 + z * 13 >> 1) % DEALS;
        return root + ROOT_BIAS << 5 | deal << 4 | patch | PLANTS;
    }

    /** The block column a quad's block stands in: behind a face, under the middle of a cross. */
    private static int column(ByteBuffer vertices, int base) {
        float x = 0f;
        float z = 0f;
        for (int v = 0; v < 4; v++) {
            x += vertices.getFloat(base + v * HardcodedVertex.STRIDE) * 0.25f;
            z += vertices.getFloat(base + v * HardcodedVertex.STRIDE + 8) * 0.25f;
        }
        x -= vertices.getFloat(base + 12) * 0.01f;
        z -= vertices.getFloat(base + 20) * 0.01f;
        return Math.max(0, Math.min(15, (int) Math.floor(z))) * 16
                + Math.max(0, Math.min(15, (int) Math.floor(x)));
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
