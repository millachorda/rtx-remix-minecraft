/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric;

/**
 * {@link RenderContext} implementation that captures quads emitted by FRAPI
 * models via {@code emitBlockQuads()}. The captured quads are converted to
 * {@link SectionBlockData.BlockQuad} records with full sprite/layer context.
 *
 * <p>Thread-local: one instance is reused per worker thread.
 */
final class FabricRenderContext implements net.fabricmc.fabric.api.renderer.v1.render.RenderContext {

    private final FabricRenderContext.CapturingQuadEmitter emitter = new FabricRenderContext.CapturingQuadEmitter();
    private final net.fabricmc.fabric.api.renderer.v1.mesh.Mesh netMesh = null;

    private net.minecraft.world.level.BlockAndTintGetter world;
    private net.minecraft.world.level.block.state.BlockState state;
    private net.minecraft.core.BlockPos pos;
    private java.util.function.Predicate<net.minecraft.core.Direction> cullTest;

    void prepare(net.minecraft.world.level.BlockAndTintGetter world,
            net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.core.BlockPos pos,
            java.util.function.Predicate<net.minecraft.core.Direction> cullTest) {
        this.world = world;
        this.state = state;
        this.pos = pos;
        this.cullTest = cullTest;
        emitter.clear();
    }

    java.util.List<com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData.BlockQuad> harvest() {
        return java.util.List.copyOf(emitter.captured);
    }

    @Override
    public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter getEmitter() {
        emitter.clear();
        return emitter;
    }

    @Override
    public boolean isFaceCulled(net.minecraft.core.Direction face) {
        if (face == null) return false;
        return cullTest != null && cullTest.test(face);
    }

    final class CapturingQuadEmitter
            implements net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter {

        private final float[] posData = new float[12];
        private final float[] uvData = new float[8];
        private final float[] normData = new float[12];
        private final boolean[] normSet = new boolean[4];
        private final int[] colors = new int[4];
        private final int[] lightmaps = new int[4];
        private final java.util.List<com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData.BlockQuad> captured = new java.util.ArrayList<>();

        private net.minecraft.core.Direction cullFaceVal;
        private net.minecraft.core.Direction nominalFaceVal;
        private net.minecraft.client.renderer.texture.TextureAtlasSprite bakedSprite;
        private int colorIndexVal = -1;
        private boolean faceNormalDirty = true;

        void clear() {
            for (int i = 0; i < 4; i++) {
                colors[i] = -1;
                lightmaps[i] = 0;
                normSet[i] = false;
            }
            java.util.Arrays.fill(posData, 0);
            java.util.Arrays.fill(uvData, 0);
            java.util.Arrays.fill(normData, 0);
            cullFaceVal = null;
            nominalFaceVal = null;
            bakedSprite = null;
            colorIndexVal = -1;
            faceNormalDirty = true;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter emit() {
            net.minecraft.core.Direction cull = cullFace();
            if (cull != null && isFaceCulled(cull)) {
                clear();
                return this;
            }

            float[] capturedPos = posData.clone();
            float[] capturedUv = uvData.clone();

            float nx = 0, ny = 0, nz = 0;
            Vector3f fn = faceNormal();
            nx = fn.x();
            ny = fn.y();
            nz = fn.z();

            int capturedColor = colors[0];
            int capturedColorIndex = colorIndexVal;

            net.minecraft.resources.ResourceLocation spriteId = null;
            float su0 = 0, sv0 = 0, su1 = 1, sv1 = 1;
            if (bakedSprite != null) {
                spriteId = bakedSprite.contents().name();
                su0 = bakedSprite.getU0();
                sv0 = bakedSprite.getV0();
                su1 = bakedSprite.getU1();
                sv1 = bakedSprite.getV1();
            }

            captured.add(new com.nvidia.rtxremix.minecraft.terrain.capture.SectionBlockData.BlockQuad(
                    capturedPos, capturedUv, nx, ny, nz, capturedColor,
                    capturedColorIndex, spriteId, su0, sv0, su1, sv1, "solid", false, false));

            clear();
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter pos(int v, float x, float y, float z) {
            int i = v * 3;
            posData[i] = x;
            posData[i + 1] = y;
            posData[i + 2] = z;
            faceNormalDirty = true;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter color(int v, int color) {
            colors[v] = color;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter uv(int v, float u, float vv) {
            int i = v * 2;
            uvData[i] = u;
            uvData[i + 1] = vv;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter lightmap(int v, int lightmap) {
            lightmaps[v] = lightmap;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter normal(int v, float x, float y, float z) {
            int i = v * 3;
            normData[i] = x;
            normData[i + 1] = y;
            normData[i + 2] = z;
            normSet[v] = true;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter cullFace(net.minecraft.core.Direction face) {
            cullFaceVal = face;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter nominalFace(net.minecraft.core.Direction face) {
            nominalFaceVal = face;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter material(net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial material) {
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter colorIndex(int colorIndex) {
            colorIndexVal = colorIndex;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter tag(int tag) {
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter spriteBake(net.minecraft.client.renderer.texture.TextureAtlasSprite sprite, int bakeFlags) {
            bakedSprite = sprite;
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter fromVanilla(int[] quadData, int startIndex) {
            for (int v = 0; v < 4; v++) {
                int off = startIndex + v * 8;
                pos(v, Float.intBitsToFloat(quadData[off]),
                        Float.intBitsToFloat(quadData[off + 1]),
                        Float.intBitsToFloat(quadData[off + 2]));
                color(v, quadData[off + 3]);
                uv(v, Float.intBitsToFloat(quadData[off + 4]),
                        Float.intBitsToFloat(quadData[off + 5]));
                lightmap(v, quadData[off + 6]);
                int packed = quadData[off + 7];
                float nx = (byte) (packed & 0xFF) / 127f;
                float ny = (byte) ((packed >> 8) & 0xFF) / 127f;
                float nz = (byte) ((packed >> 16) & 0xFF) / 127f;
                if (nx != 0 || ny != 0 || nz != 0) {
                    normal(v, nx, ny, nz);
                }
            }
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter fromVanilla(net.minecraft.client.renderer.block.model.BakedQuad quad,
                net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial material,
                net.minecraft.core.Direction cullFace) {
            cullFaceVal = cullFace;
            colorIndexVal = quad.getTintIndex();
            bakedSprite = quad.getSprite();
            nominalFaceVal = quad.getDirection();

            int[] vd = quad.getVertices();
            for (int v = 0; v < 4; v++) {
                int off = v * 8;
                pos(v, Float.intBitsToFloat(vd[off]),
                        Float.intBitsToFloat(vd[off + 1]),
                        Float.intBitsToFloat(vd[off + 2]));
                color(v, vd[off + 3]);
                uv(v, Float.intBitsToFloat(vd[off + 4]),
                        Float.intBitsToFloat(vd[off + 5]));
                lightmap(v, vd[off + 6]);
                int packed = vd[off + 7];
                float nx = (byte) (packed & 0xFF) / 127f;
                float ny = (byte) ((packed >> 8) & 0xFF) / 127f;
                float nz = (byte) ((packed >> 16) & 0xFF) / 127f;
                if (nx != 0 || ny != 0 || nz != 0) {
                    normal(v, nx, ny, nz);
                }
            }
            return this;
        }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter copyFrom(net.fabricmc.fabric.api.renderer.v1.mesh.QuadView source) {
            for (int v = 0; v < 4; v++) {
                pos(v, source.x(v), source.y(v), source.z(v));
                color(v, source.color(v));
                uv(v, source.u(v), source.v(v));
                lightmap(v, source.lightmap(v));
                if (source.hasNormal(v)) {
                    normal(v, source.normalX(v), source.normalY(v), source.normalZ(v));
                } else {
                    normSet[v] = false;
                }
            }
            cullFace(source.cullFace());
            nominalFace(source.nominalFace());
            colorIndex(source.colorIndex());
            tag(source.tag());
            return this;
        }

        @Override
        public float x(int v) { return posData[v * 3]; }
        @Override
        public float y(int v) { return posData[v * 3 + 1]; }
        @Override
        public float z(int v) { return posData[v * 3 + 2]; }

        @Override
        public float posByIndex(int v, int coordIndex) {
            return posData[v * 3 + coordIndex];
        }

        @Override
        public int color(int v) { return colors[v]; }

        @Override
        public float u(int v) { return uvData[v * 2]; }

        @Override
        public float v(int v) { return uvData[v * 2 + 1]; }

        @Override
        public int lightmap(int v) { return lightmaps[v]; }

        @Override
        public boolean hasNormal(int v) { return normSet[v]; }

        @Override
        public float normalX(int v) {
            return normSet[v] ? normData[v * 3] : Float.NaN;
        }

        @Override
        public float normalY(int v) {
            return normSet[v] ? normData[v * 3 + 1] : Float.NaN;
        }

        @Override
        public float normalZ(int v) {
            return normSet[v] ? normData[v * 3 + 2] : Float.NaN;
        }

        @Override
        public net.minecraft.core.Direction cullFace() { return cullFaceVal; }

        @Override
        public net.minecraft.core.Direction lightFace() {
            return nominalFaceVal != null ? nominalFaceVal
                    : net.minecraft.core.Direction.getNearest(faceNormal().x(), faceNormal().y(), faceNormal().z());
        }

        @Override
        public net.minecraft.core.Direction nominalFace() { return nominalFaceVal; }

        @Override
        public net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial material() {
            return null;
        }

        @Override
        public int colorIndex() { return colorIndexVal; }

        @Override
        public int tag() { return 0; }

        @Override
        public void toVanilla(int[] target, int targetIndex) {
            for (int v = 0; v < 4; v++) {
                int off = targetIndex + v * 8;
                target[off] = Float.floatToRawIntBits(posData[v * 3]);
                target[off + 1] = Float.floatToRawIntBits(posData[v * 3 + 1]);
                target[off + 2] = Float.floatToRawIntBits(posData[v * 3 + 2]);
                target[off + 3] = colors[v];
                target[off + 4] = Float.floatToRawIntBits(uvData[v * 2]);
                target[off + 5] = Float.floatToRawIntBits(uvData[v * 2 + 1]);
                target[off + 6] = lightmaps[v];
                int nx = (int) (normData[v * 3] * 127) & 0xFF;
                int ny = (int) (normData[v * 3 + 1] * 127) & 0xFF;
                int nz = (int) (normData[v * 3 + 2] * 127) & 0xFF;
                target[off + 7] = nx | (ny << 8) | (nz << 16);
            }
        }

        private Vector3f faceNormal() {
            return new Vector3f(0, 1, 0);
        }

        static class Vector3f {
            final float x, y, z;
            Vector3f(float x, float y, float z) { this.x = x; this.y = y; this.z = z; }
        }
    }
}