/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.RenderRegionStoragePool;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionSnapshotRelease;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;

/**
 * A section snapshot for a render region whose block-state copy draws its storage from
 * {@link RenderRegionStoragePool} and gives it back when the last region holding the snapshot
 * has been consumed. Snapshots are shared between the regions one frame's section updates
 * build from one {@code RenderRegionCache}, hence the count, and the builder holds its own
 * reference until its caller is done with it. The pool flag is set around the copy, and the
 * builder's reference taken, by {@link ChunkRendererRegionBuilderMixin}; vanilla's own
 * snapshot code is untouched.
 */
@Mixin(SectionCopy.class)
public abstract class RenderedChunkMixin implements RegionSnapshotRelease {

    @Shadow
    @Final
    @Mutable
    private PalettedContainer<BlockState> section;

    private final AtomicInteger rtxremix$regions = new AtomicInteger();
    private volatile boolean rtxremix$recycled;

    @Override
    public void rtxremix$retain() {
        if (rtxremix$recycled) {
            // A region assembled from a snapshot nothing held any more would read recycled
            // storage; fail here instead of meshing garbage.
            throw new IllegalStateException("render region snapshot retained after its last release");
        }
        rtxremix$regions.incrementAndGet();
    }

    @Override
    public void rtxremix$release() {
        if (rtxremix$regions.decrementAndGet() != 0) {
            return;
        }
        PalettedContainer<BlockState> container = section;
        rtxremix$recycled = true;
        if (container == null) {
            return;
        }
        // Nothing may read the snapshot after its last release. Drop the container before
        // its storage is recycled, so a stale read sees an empty section rather than
        // whatever the recycled array holds next.
        section = null;
        if (container.data.storage() instanceof SimpleBitStorage packed) {
            RenderRegionStoragePool.release(packed.getRaw());
        }
    }
}
