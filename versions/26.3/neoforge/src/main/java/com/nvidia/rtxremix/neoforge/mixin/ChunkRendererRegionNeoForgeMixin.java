/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.RegionSnapshotOwner;
import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.neoforged.neoforge.model.data.ModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Retains pooled snapshots for NeoForge's model-data-aware render region, the constructor
 * {@code RenderRegionCache.createRegion} calls.
 */
@Mixin(RenderSectionRegion.class)
abstract class ChunkRendererRegionNeoForgeMixin {
    @Inject(
            method = "<init>(Lnet/minecraft/client/multiplayer/ClientLevel;III"
                    + "[Lnet/minecraft/client/renderer/chunk/SectionCopy;"
                    + "Lit/unimi/dsi/fastutil/longs/Long2ObjectFunction;)V",
            at = @At("RETURN"))
    private void rtxremix$retainSnapshots(
            ClientLevel level,
            int minSectionX,
            int minSectionY,
            int minSectionZ,
            SectionCopy[] sections,
            Long2ObjectFunction<ModelData> modelDataSnapshot,
            CallbackInfo ci) {
        ((RegionSnapshotOwner) this).rtxremix$retainSnapshots();
    }
}
