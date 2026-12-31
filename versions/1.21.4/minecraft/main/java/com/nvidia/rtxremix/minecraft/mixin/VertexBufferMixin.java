/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.BufferType;
import com.mojang.blaze3d.buffers.BufferUsage;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.nvidia.rtxremix.minecraft.gl.DynamicBufferUpload;
import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps a DYNAMIC vertex buffer's index buffer across uploads. Vanilla deletes it and creates
 * another each time, which leaves the old storage to the driver just as re-specifying it does;
 * see {@link DynamicBufferUpload}. {@link GpuBufferMixin} overwrites the kept allocation.
 */
@Mixin(VertexBuffer.class)
public abstract class VertexBufferMixin {
    // Both overloads are named explicitly: the refmap keys one selector string to one
    // intermediary method, so a bare overloaded name would reach only one of them in a
    // production (intermediary-mapped) client.
    private static final String rtxremix$UPLOAD_INDICES =
            "uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder$Result;)V";
    private static final String rtxremix$UPLOAD_MESH_INDICES =
            "uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/MeshData$DrawState;Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/systems/RenderSystem$AutoStorageIndexBuffer;";

    @Shadow
    @Final
    private BufferUsage usage;

    @Shadow
    private GpuBuffer indexBuffer;

    @WrapOperation(
            method = {rtxremix$UPLOAD_INDICES, rtxremix$UPLOAD_MESH_INDICES},
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/GpuBuffer;close()V"))
    private void rtxremix$keepDynamicIndices(GpuBuffer buffer, Operation<Void> original) {
        if (usage != BufferUsage.DYNAMIC_WRITE) {
            original.call(buffer);
        }
    }

    @WrapOperation(
            method = {rtxremix$UPLOAD_INDICES, rtxremix$UPLOAD_MESH_INDICES},
            at = @At(
                    value = "NEW",
                    target = "(Lcom/mojang/blaze3d/buffers/BufferType;Lcom/mojang/blaze3d/buffers/BufferUsage;Ljava/nio/ByteBuffer;)Lcom/mojang/blaze3d/buffers/GpuBuffer;"))
    private GpuBuffer rtxremix$reuseDynamicIndices(
            BufferType type, BufferUsage usage, ByteBuffer data, Operation<GpuBuffer> original) {
        GpuBuffer kept = indexBuffer;
        if (kept == null || usage != BufferUsage.DYNAMIC_WRITE) {
            return original.call(type, usage, data);
        }
        kept.resize(data.remaining());
        kept.write(data, 0);
        return kept;
    }
}
