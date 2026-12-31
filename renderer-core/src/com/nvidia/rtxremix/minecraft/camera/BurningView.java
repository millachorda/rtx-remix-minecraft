/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.camera;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.InstanceInfoBlendEXT;
import com.nvidia.rtxremix.MaterialInfo;
import com.nvidia.rtxremix.MaterialInfoOpaqueEXT;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.TextureFormat;
import com.nvidia.rtxremix.TexturePurpose;
import com.nvidia.rtxremix.Transform;
import com.nvidia.rtxremix.minecraft.asset.RemixInstance;
import com.nvidia.rtxremix.minecraft.asset.RemixInstanceStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterialStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshSurface;
import com.nvidia.rtxremix.minecraft.asset.RemixTexture;
import com.nvidia.rtxremix.minecraft.asset.RemixTextureStore;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Soft flames licking up from the foot of a burning player's view, in place of
 * vanilla's overlay: that one draws its 16-pixel sprite over half the finished
 * picture, as flat orange squares with no light of their own.
 *
 * <p>One curved strip travels with the camera. Its texture is a sheet of
 * {@link #FRAMES} frames generated here, which loops, and which the runtime plays.
 * Render thread only.
 */
public final class BurningView {
    static final int CELL = 64;
    static final int SIDE = 4;
    static final int FRAMES = SIDE * SIDE;
    private static final int SHEET = CELL * SIDE;
    private static final int FRAMES_PER_SECOND = 14;
    private static final float GLOW = 6f;
    /** The strip in camera space: how far ahead, where it starts, how high it reaches, in blocks. */
    private static final float AHEAD = 0.45f;
    private static final float FOOT = -0.36f;
    private static final float TOP = -0.10f;
    private static final int PANELS = 4;
    private static final float PANEL_WIDTH = 0.34f;

    private final Transform transform = Transform.identity();
    private RemixInstance instance;

    /** Shows the flames for this frame, or takes them away; the vectors are the camera's axes. */
    public void draw(RemixAPI api, boolean burning, double x, double y, double z,
                     float[] right, float[] up, float[] forward) {
        if (!burning) {
            if (instance != null && !instance.isDeletedFast()) instance.hideFromScene(api);
            return;
        }
        if (instance == null || instance.isDeletedFast() || instance.getMesh().isDeletedFast()) {
            instance = create();
        }
        float[] m = transform.matrix;
        for (int row = 0; row < 3; row++) {
            m[row * 4] = right[row];
            m[row * 4 + 1] = up[row];
            m[row * 4 + 2] = forward[row];
        }
        transform.setTranslation((float) x, (float) y, (float) z);
        instance.setTransform(transform);
        instance.drawFast(api);
    }

    private static RemixInstance create() {
        ByteBuffer pixels = DirectBufferPool.acquire(SHEET * SHEET * 4);
        pixels.put(sheet()).flip();
        RemixTexture texture = RemixTextureStore.get().create(
                new RemixTexture(SHEET, SHEET, TextureFormat.RGBA8_SRGB, TexturePurpose.COLOR, pixels));
        RemixMaterial material = RemixMaterialStore.get().create(new RemixMaterial(MaterialInfo.builder()
                .albedoTexture(texture.getHandle())
                .emissiveTexture(texture.getHandle())
                .emissiveIntensity(GLOW)
                .filterMode(1)
                .spriteSheetRow(SIDE)
                .spriteSheetCol(SIDE)
                .spriteSheetFps(FRAMES_PER_SECOND)
                .opaqueExt(MaterialInfoOpaqueEXT.builder()
                        .roughnessConstant(1f)
                        .metallicConstant(0f)
                        .blendEnabled(true)
                        .blendType(MaterialInfoOpaqueEXT.BLEND_TYPE_ALPHA_EMISSIVE)
                        .build())
                .build(), List.of(texture), null));
        RemixMesh mesh = RemixMeshStore.get().create(new RemixMesh(
                new RemixMeshSurface[] {strip(material)}));
        RemixInstance created = new RemixInstance(mesh)
                .setBlendExt(InstanceInfoBlendEXT.textureTimesVertexColorAlphaBlend(1))
                .setDoubleSided(true);
        RemixInstanceStore.get().create(created);
        return created;
    }

    private static RemixMeshSurface strip(RemixMaterial material) {
        HardcodedVertex[] vertices = new HardcodedVertex[PANELS * 4];
        int[] indices = new int[PANELS * 6];
        for (int panel = 0; panel < PANELS; panel++) {
            float left = (panel - PANELS / 2f) * PANEL_WIDTH;
            for (int corner = 0; corner < 4; corner++) {
                boolean rightSide = corner == 1 || corner == 2;
                boolean high = corner >= 2;
                float x = rightSide ? left + PANEL_WIDTH : left;
                // Nearer at the sides, so the strip bends around the view; every other panel mirrored.
                float ahead = AHEAD - 0.25f * x * x;
                vertices[panel * 4 + corner] = new HardcodedVertex(
                        new float[] {x, high ? TOP : FOOT, ahead}, new float[] {0f, 0f, -1f},
                        new float[] {rightSide == (panel % 2 == 0) ? 1f : 0f, high ? 0f : 1f}, 0xFFFFFFFF);
            }
            int[] quad = {0, 1, 2, 0, 2, 3};
            for (int i = 0; i < 6; i++) indices[panel * 6 + i] = panel * 4 + quad[i];
        }
        return new RemixMeshSurface(material).setVertices(vertices).setIndices(indices);
    }

    /** The whole sheet as RGBA bytes, frame by frame from the top left. */
    static byte[] sheet() {
        byte[] out = new byte[SHEET * SHEET * 4];
        for (int frame = 0; frame < FRAMES; frame++) {
            for (int py = 0; py < CELL; py++) {
                for (int px = 0; px < CELL; px++) {
                    float heat = heat((px + 0.5f) / CELL, 1f - (py + 0.5f) / CELL, (float) frame / FRAMES);
                    int at = ((frame / SIDE * CELL + py) * SHEET + frame % SIDE * CELL + px) * 4;
                    out[at] = channel(0.55f + 0.9f * heat);
                    out[at + 1] = channel(1.15f * heat * heat + 0.12f * heat);
                    out[at + 2] = channel(0.55f * heat * heat * heat * heat);
                    out[at + 3] = channel(0.75f * smooth(heat * 1.6f));
                }
            }
        }
        return out;
    }

    /**
     * Heat of the flames at {@code u} across and {@code v} up, 0 to 1. None along the
     * frame's edges, so a cell never bleeds into the next. {@code time} loops at 1.
     */
    static float heat(float u, float v, float time) {
        float wave = 0.6f * noise(u * 4f, v * 2f - time * 4f, 4, 4) + 0.4f * noise(u * 8f, v * 4f - time * 8f, 8, 8);
        float edges = smooth(u * 12f) * smooth((1f - u) * 12f) * smooth(v * 24f) * smooth((1f - v) * 12f);
        return Math.max(0f, Math.min(1f, (1.35f * wave + 0.35f - 1.25f * v) * edges));
    }

    /** Smooth value noise that repeats every {@code periodX} and {@code periodY} cells. */
    private static float noise(float x, float y, int periodX, int periodY) {
        int x0 = (int) Math.floor(x);
        int y0 = (int) Math.floor(y);
        float fx = smooth(x - x0);
        float fy = smooth(y - y0);
        float top = mix(lattice(x0, y0, periodX, periodY), lattice(x0 + 1, y0, periodX, periodY), fx);
        float low = mix(lattice(x0, y0 + 1, periodX, periodY), lattice(x0 + 1, y0 + 1, periodX, periodY), fx);
        return mix(top, low, fy);
    }

    private static float lattice(int x, int y, int periodX, int periodY) {
        int hash = Math.floorMod(x, periodX) * 374761393 + Math.floorMod(y, periodY) * 668265263 + periodX * 1274126177;
        hash = (hash ^ hash >>> 13) * 1274126177;
        return ((hash ^ hash >>> 16) & 0xFFFF) / 65535f;
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static float smooth(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return c * c * (3f - 2f * c);
    }

    private static byte channel(float value) {
        return (byte) Math.round(255f * Math.max(0f, Math.min(1f, value)));
    }
}
