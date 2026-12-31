/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.platform.GlStateManager;
import com.nvidia.rtxremix.minecraft.gl.DynamicBufferUpload;
import java.nio.ByteBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Routes the {@code glBufferData} re-specification of DYNAMIC buffers through
 * {@link DynamicBufferUpload}. Other uploads keep the original call.
 */
@Mixin(GpuBuffer.class)
public abstract class GpuBufferMixin {
    private DynamicBufferUpload.Storage rtxremix$storage;

    @Redirect(
            method = "write",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glBufferData(ILjava/nio/ByteBuffer;I)V",
                    remap = false))
    private void rtxremix$uploadWhole(int target, ByteBuffer data, int usage) {
        if (!DynamicBufferUpload.handles(usage)) {
            GlStateManager._glBufferData(target, data, usage);
            return;
        }
        if (rtxremix$storage == null) {
            rtxremix$storage = new DynamicBufferUpload.Storage();
        }
        DynamicBufferUpload.upload(target, data, usage, rtxremix$storage);
    }

    /** A partial first write allocates the buffer's own size, so the recorded capacity is void. */
    @Redirect(
            method = "write",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glBufferData(IJI)V",
                    remap = false))
    private void rtxremix$allocateForPartialWrite(int target, long size, int usage) {
        rtxremix$storage = null;
        GlStateManager._glBufferData(target, size, usage);
    }
}
