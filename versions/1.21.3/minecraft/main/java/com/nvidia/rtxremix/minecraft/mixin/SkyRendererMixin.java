/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.nvidia.rtxremix.minecraft.sky.WorldRendererStarAccess;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps the star field vanilla builds for the Remix star mesh. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin implements WorldRendererStarAccess {
    // No initialiser: SkyRenderer builds its star buffer from its own field initialisers,
    // which may run before a merged one and would then lose the captured positions.
    private float[] rtxremix$starVertices;

    @Inject(method = "drawStars", at = @At("RETURN"))
    private void rtxremix$captureStarVertices(
            Tesselator tessellator,
            CallbackInfoReturnable<MeshData> cir) {
        MeshData builtBuffer = cir.getReturnValue();
        MeshData.DrawState parameters = builtBuffer.drawState();
        int positionOffset = parameters.format().getOffset(VertexFormatElement.POSITION);
        if (positionOffset < 0) {
            rtxremix$starVertices = null;
            return;
        }

        int vertexCount = parameters.vertexCount();
        int stride = parameters.format().getVertexSize();
        ByteBuffer vertices = builtBuffer.vertexBuffer().duplicate().order(ByteOrder.nativeOrder());
        float[] positions = new float[vertexCount * 3];
        for (int vertex = 0; vertex < vertexCount; vertex++) {
            int source = vertex * stride + positionOffset;
            int destination = vertex * 3;
            positions[destination] = vertices.getFloat(source);
            positions[destination + 1] = vertices.getFloat(source + Float.BYTES);
            positions[destination + 2] = vertices.getFloat(source + 2 * Float.BYTES);
        }
        rtxremix$starVertices = positions;
    }

    @Override
    public float[] rtxremix$copyStarVertices() {
        return rtxremix$starVertices == null ? new float[0] : rtxremix$starVertices.clone();
    }
}
