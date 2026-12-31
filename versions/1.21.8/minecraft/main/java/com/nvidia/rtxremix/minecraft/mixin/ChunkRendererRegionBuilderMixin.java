/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionBuilderRelease;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionSnapshotRelease;
import com.nvidia.rtxremix.minecraft.terrain.capture.RenderRegionStoragePool;
import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionCopy;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The region builder's side of snapshot pooling. While the builder copies a section it has not
 * cached yet, the current thread is marked as taking a region snapshot, so the
 * {@code SectionCopy}'s block-state copy draws pooled storage ({@link RenderedChunkMixin}), and
 * the builder takes its reference on the new snapshot; see {@link RegionBuilderRelease}.
 */
@Mixin(RenderRegionCache.class)
public abstract class ChunkRendererRegionBuilderMixin implements RegionBuilderRelease {

    @Shadow
    @Final
    private Long2ObjectMap<SectionCopy> sectionCopyCache;

    @WrapOperation(
            method = "getSectionDataCopy",
            at = @At(
                    value = "INVOKE",
                    target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;computeIfAbsent"
                            + "(JLit/unimi/dsi/fastutil/longs/Long2ObjectFunction;)Ljava/lang/Object;"))
    private Object rtxremix$snapshotWithPooledStorage(
            Long2ObjectMap<?> cache,
            long sectionKey,
            Long2ObjectFunction<?> copySection,
            Operation<Object> original) {
        int cached = cache.size();
        Object snapshot;
        RenderRegionStoragePool.beginCopying();
        try {
            snapshot = original.call(cache, sectionKey, copySection);
        } finally {
            RenderRegionStoragePool.endCopying();
        }
        if (cache.size() != cached) {
            // A new snapshot: the builder's reference, dropped by rtxremix$releaseSnapshots.
            ((RegionSnapshotRelease) snapshot).rtxremix$retain();
        }
        return snapshot;
    }

    @Override
    public void rtxremix$releaseSnapshots() {
        for (SectionCopy snapshot : sectionCopyCache.values()) {
            ((RegionSnapshotRelease) snapshot).rtxremix$release();
        }
        sectionCopyCache.clear();
    }
}
