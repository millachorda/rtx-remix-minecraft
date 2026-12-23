/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.RegionSnapshotRelease;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.renderer.ChunkBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;

/**
 * Releases a rebuild task's region snapshot once the section build that read it has
 * returned. In 1.20.1 {@code doTask} lives on {@code ChunkCompileTask} rather than
 * {@code RebuildTask}, and {@code ChunkCompileTask} references {@code RenderChunk} which in
 * turn holds the {@code RebuildTask} whose {@code region} field we need.
 */
@Mixin(ChunkRenderDispatcher.RenderChunk.ChunkCompileTask.class)
public abstract class RebuildTaskMixin {

    @Shadow
    private ChunkRenderDispatcher.RenderChunk rtxremix$chunk;

    private RenderChunkRegion rtxremix$consumed;

    @Inject(method = "doTask", at = @At("HEAD"))
    private void rtxremix$captureRegion(ChunkBufferBuilderPack buffers, CallbackInfoReturnable<?> cir) {
        rtxremix$consumed = rtxremix$region(rtxremix$chunk);
    }

    @Inject(method = "doTask", at = @At("RETURN"))
    private void rtxremix$releaseRegion(ChunkBufferBuilderPack buffers, CallbackInfoReturnable<?> cir) {
        RenderChunkRegion consumed = rtxremix$consumed;
        rtxremix$consumed = null;
        if (consumed != null) {
            ((RegionSnapshotRelease) consumed).rtxremix$release();
        }
    }

    private static RenderChunkRegion rtxremix$region(ChunkRenderDispatcher.RenderChunk chunk) {
        try {
            Field rebuildTaskField = chunk.getClass().getDeclaredField("field_20834");
            rebuildTaskField.setAccessible(true);
            Object rebuildTask = rebuildTaskField.get(chunk);
            if (rebuildTask == null) {
                return null;
            }
            Field regionField = rebuildTask.getClass().getDeclaredField("field_20838");
            regionField.setAccessible(true);
            return (RenderChunkRegion) regionField.get(rebuildTask);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to access RebuildTask.region via reflection", e);
        }
    }
}
