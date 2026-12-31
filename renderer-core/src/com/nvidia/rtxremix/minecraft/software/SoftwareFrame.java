/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

/** What one Minecraft version tells the software renderer about a frame. Colours are as displayed. */
public final class SoftwareFrame {
    /** GL texture names of Minecraft's main target, block atlas and light map. */
    public int colorTexture;
    public int depthTexture;
    public int atlasTexture;
    public int lightMapTexture;
    public int width;
    public int height;

    /** Projection times view rotation, column-major, for camera-relative positions. */
    public final float[] viewProjection = new float[16];
    /** Whether clip z runs 0 to 1 instead of -1 to 1. */
    public boolean zeroToOneDepth;
    /** The depth the buffer is cleared to: 1, or 0 when nearer is greater. */
    public float clearDepth = 1;

    public double cameraX;
    public double cameraY;
    public double cameraZ;
    public boolean cameraInWater;

    public final float[] fogColor = new float[4];
    /** Fog start and end by distance, then by horizontal distance. */
    public final float[] fogRange = {1e9f, 2e9f, 1e9f, 2e9f};
    /** Minecraft's shade of down, up, z and x block faces. */
    public final float[] faceShade = {0.5f, 1.0f, 0.8f, 0.6f};

    /** Sun angle in radians, 0 at noon and growing towards sunset. */
    public float sunAngle;
    public float moonBrightness = 1;
    public float rain;
    /** False in the Nether and the End, where the fog colour alone lights open space. */
    public boolean hasSkyLight = true;
    public final float[] skyColor = new float[3];
    /** 0 to 1. */
    public float nightVision;
    /** The brightness option, 0 to 1. */
    public float brightness;
    public float timeSeconds;

    /** Entities that cast a shadow: centre x, y, z in the world, half width, half height, 1 if moving. */
    public static final int MAX_ENTITIES = 24;
    public final double[] entities = new double[MAX_ENTITIES * 6];
    public int entityCount;

    /** Adds an entity standing at a place; those beyond the limit cast no shadow. */
    public void addEntity(double x, double feetY, double z, double width, double height, boolean moving) {
        if (entityCount < MAX_ENTITIES && width > 0.2 && height > 0.2) {
            int at = entityCount++ * 6;
            entities[at] = x;
            entities[at + 1] = feetY + height / 2;
            entities[at + 2] = z;
            entities[at + 3] = width / 2;
            entities[at + 4] = height / 2;
            entities[at + 5] = moving ? 1 : 0;
        }
    }
    /** Whether the window has focus; Minecraft lowers the frame rate of windows that do not. */
    public boolean focused = true;
}
