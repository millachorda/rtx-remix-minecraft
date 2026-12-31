/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import org.joml.Vector3f;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.nvidia.rtxremix.minecraft.sky.WorldRendererStarAccess;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps the star field vanilla builds for the Remix star mesh. */
@Mixin(SkyRenderer.class)
public abstract class SkyRendererMixin implements WorldRendererStarAccess {
    // Created on first use: SkyRenderer builds its star buffer from its own field
    // initialisers, which may run before a merged one and would then lose the positions.
    private FloatArrayList rtxremix$starVertices;

    @WrapOperation(
            method = "buildStars",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/VertexConsumer;addVertex(Lorg/joml/Vector3f;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private VertexConsumer rtxremix$captureStarVertex(
            VertexConsumer consumer, Vector3f position, Operation<VertexConsumer> original) {
        if (rtxremix$starVertices == null) {
            rtxremix$starVertices = new FloatArrayList();
        }
        rtxremix$starVertices.add(position.x);
        rtxremix$starVertices.add(position.y);
        rtxremix$starVertices.add(position.z);
        return original.call(consumer, position);
    }

    @Override
    public float[] rtxremix$copyStarVertices() {
        return rtxremix$starVertices == null ? new float[0] : rtxremix$starVertices.toFloatArray();
    }
}
