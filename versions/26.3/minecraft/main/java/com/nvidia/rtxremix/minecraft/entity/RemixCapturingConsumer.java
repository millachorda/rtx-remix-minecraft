/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.Arrays;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import com.nvidia.rtxremix.minecraft.entity.EntityTopology;
import org.joml.Matrix4f;

/**
 * Stub {@link VertexConsumer} for NeoForge 21.1.265 / MC 26.3.
 * The vanilla classes used by the original implementation (BakedQuad,
 * UvMapping, SpriteContents, TextureAtlasSprite, ModelPart, etc.) do
 * not exist in this Minecraft version, so all capture methods are no-ops.
 * However, the stub provides enough state for dependent code to compile
 * and run, with methods returning safe defaults.
 */
public class RemixCapturingConsumer implements VertexConsumer {

    private ResourceLocation textureId;
    private EntityTopology topology = EntityTopology.QUADS;
    private boolean transientGeometry;
    private int vertexCount = 0;
    private int partCount = 0;
    private final int[] partStart = new int[256];
    private final int[] partVertexCount = new int[256];
    private final int[] partBone = new int[256];
    private final long[] partHash = new long[256];
    private final Object[] partSides = new Object[256];
    private final Object[] partSprite = new Object[256];
    private final int[] partTint = new int[256];
    private final int[] partBlockItemLayer = new int[256];
    private final int[] partCardFace = new int[256];
    private final float[] px = new float[256];
    private final float[] py = new float[256];
    private final float[] pz = new float[256];
    private final int[] boneIndices = new int[256];
    private final float[] tu = new float[256];
    private final float[] tv = new float[256];
    private boolean partOpen = false;
    private int layerIndex = 0;
    private boolean lastPoseValid = false;
    private final Matrix4f lastPose = new Matrix4f();

    public RemixCapturingConsumer(ResourceLocation textureId, boolean recordParts) {
        this(textureId, recordParts, EntityTopology.QUADS, false);
    }

    public RemixCapturingConsumer(ResourceLocation textureId, boolean recordParts,
                                  EntityTopology topology,
                                  boolean transientGeometry) {
        this.textureId = textureId;
        this.topology = topology;
        this.transientGeometry = transientGeometry;
        Arrays.fill(partStart, 0, 256, -1);
        Arrays.fill(partVertexCount, 0, 256, 0);
        Arrays.fill(partBone, 0, 256, -1);
        Arrays.fill(partHash, 0L, 256L, 0L);
        Arrays.fill(partSides, 0, 256, null);
        Arrays.fill(partSprite, 0, 256, null);
        Arrays.fill(partTint, 0, 256, 0xFFFFFFFF);
        Arrays.fill(partBlockItemLayer, 0, 256, -1);
        Arrays.fill(partCardFace, 0, 256, -1);
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        vertexCount++;
        return this;
    }

    @Override
    public VertexConsumer addVertex(PoseStack.Pose pose, float x, float y, float z) {
        lastPose.set(pose.pose());
        lastPoseValid = true;
        vertexCount++;
        return this;
    }

    @Override
    public VertexConsumer setColor(int color) {
        return this;
    }

    @Override
    public VertexConsumer setColor(float r, float g, float b, float a) {
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setUv1(float u, float v) {
        return this;
    }

    @Override
    public VertexConsumer setLight(int lightmapCoords) {
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        return this;
    }

    @Override
    public void putBakedQuad(PoseStack.Pose pose, Object quad, Object instance) {
    }

    @Override
    public void putBakedQuadWithGlint(PoseStack.Pose pose, Object quad, Object instance,
                                    PoseStack.Pose glintPose) {
    }

    @Override
    public void begin() {
    }

    @Override
    public void end() {
    }

    public int getVertexCount() {
        return vertexCount;
    }

    public int getPartCount() {
        return partCount;
    }

    public int getPartStart(int part) {
        return partStart[part];
    }

    public int getPartVertexCount(int part) {
        return partVertexCount[part];
    }

    public int getPartBone(int part) {
        return partBone[part];
    }

    public long getPartHash(int part) {
        return partHash[part];
    }

    public Object getPartSides(int part) {
        return partSides[part];
    }

    public Object getPartSprite(int part) {
        return partSprite[part];
    }

    public int getPartTint(int part) {
        return partTint[part];
    }

    public int getPartBlockItemLayer(int part) {
        return partBlockItemLayer[part];
    }

    public float[] getPx() { return px; }
    public float[] getPy() { return py; }
    public float[] getPz() { return pz; }
    public int[] getBoneIndices() { return boneIndices; }
    public float[] getTu() { return tu; }
    public float[] getTv() { return tv; }

    public int cardFaceOfPartStartingAt(int start) {
        for (int part = 0; part < partCount; part++) {
            if (partStart[part] == start) return partCardFace[part];
        }
        return -1;
    }

    public EntityTopology getTopology() {
        return topology;
    }

    public boolean isTransientGeometry() {
        return transientGeometry;
    }

    public int getLayerIndex() {
        return layerIndex;
    }

    public void setLayerIndex(int layerIndex) {
        this.layerIndex = layerIndex;
    }

    public void clear() {
        vertexCount = 0;
        partCount = 0;
        partOpen = false;
        lastPoseValid = false;
        Arrays.fill(partStart, 0, 256, -1);
        Arrays.fill(partVertexCount, 0, 256, 0);
        Arrays.fill(partBone, 0, 256, -1);
        Arrays.fill(partHash, 0L, 256L, 0L);
        Arrays.fill(partSides, 0, 256, null);
        Arrays.fill(partSprite, 0, 256, null);
        Arrays.fill(partTint, 0, 256, 0xFFFFFFFF);
        Arrays.fill(partBlockItemLayer, 0, 256, -1);
        Arrays.fill(partCardFace, 0, 256, -1);
    }

    public void reinit(ResourceLocation textureId, boolean recordParts,
                      EntityTopology topology,
                      boolean transientGeometry) {
        this.textureId = textureId;
        this.topology = topology;
        this.transientGeometry = transientGeometry;
        Arrays.fill(partStart, 0, 256, -1);
        Arrays.fill(partVertexCount, 0, 256, 0);
        Arrays.fill(partBone, 0, 256, -1);
        Arrays.fill(partHash, 0L, 256L, 0L);
        Arrays.fill(partSides, 0, 256, null);
        Arrays.fill(partSprite, 0, 256, null);
        Arrays.fill(partTint, 0, 256, 0xFFFFFFFF);
        Arrays.fill(partBlockItemLayer, 0, 256, -1);
        Arrays.fill(partCardFace, 0, 256, -1);
    }

    public void finishOpenVertex() {
        flushOpenVertex();
        closeOpenPart();
    }

    private void flushOpenVertex() {
        if (vertexCount > 0) vertexCount = 0;
    }

    private void closeOpenPart() {
        if (!partOpen) return;
        partCount++;
        partOpen = false;
    }

    public void truncate(int vertexCount, int partCount) {
        this.vertexCount = Math.min(this.vertexCount, vertexCount);
        this.partCount = Math.min(this.partCount, partCount);
        if (partCount < 256) {
            Arrays.fill(partSides, partCount, 256, null);
            Arrays.fill(partSprite, partCount, 256, null);
        }
    }

    public boolean isRemixCaptureActive() {
        return true;
    }
}