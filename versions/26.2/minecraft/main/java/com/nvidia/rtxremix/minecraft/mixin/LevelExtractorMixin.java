/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

// DRAFT for the terrain owner: belongs at M\mixin\LevelExtractorMixin.java and in
// rtx-remix-renderer.mixins.json "client". These are the WorldRendererMixin hooks
// whose vanilla code moved from LevelRenderer to LevelExtractor in 26.2.

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.terrain.ChunkBuilderBlockEntityAccess;
import com.nvidia.rtxremix.minecraft.terrain.NeighbourReflagFilter;
import com.nvidia.rtxremix.minecraft.terrain.OffscreenSectionCompiles;
import com.nvidia.rtxremix.minecraft.terrain.OffscreenSectionSweep;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionBuilderRelease;
import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkArrayIterator;
import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkStorageSectionAccess;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.util.Arrays;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
    private static final int rtxremix$BLOCK_ENTITY_CHUNK_LIST_INITIAL_CAPACITY = 32_768;

    @Shadow @Final private LevelRenderer levelRenderer;

    @Shadow private @Nullable ClientLevel level;

    @Shadow public abstract void setSectionDirty(int sectionX, int sectionY, int sectionZ);

    private SectionRenderDispatcher.RenderSection[] rtxremix$blockEntityChunks =
            new SectionRenderDispatcher.RenderSection[rtxremix$BLOCK_ENTITY_CHUNK_LIST_INITIAL_CAPACITY];
    private int rtxremix$blockEntityChunkBufferUsed;
    private final BuiltChunkArrayIterator rtxremix$blockEntityChunkIterator = new BuiltChunkArrayIterator();
    private RenderRegionCache rtxremix$frameRegionBuilder;

    /**
     * Port of 1.21.1 WorldRendererMixin.rtxremix$captureEntityInPlace, extraction half:
     * captures each entity from the render state vanilla just extracted for it.
     * WorldRendererMixin.rtxremix$skipEntitiesCapturedInPlace skips vanilla's
     * submit of captured states (keeping the outline-only submit).
     */
    @WrapOperation(
            method = "extractVisibleEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extractEntity(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;"
            ))
    private net.minecraft.client.renderer.entity.state.EntityRenderState rtxremix$captureEntityInPlace(
            LevelExtractor extractor,
            net.minecraft.world.entity.Entity entity,
            float partialTicks,
            Operation<net.minecraft.client.renderer.entity.state.EntityRenderState> original) {
        var state = original.call(extractor, entity, partialTicks);
        com.nvidia.rtxremix.minecraft.RemixRenderer renderer = MinecraftRuntime.renderer();
        if (renderer != null) {
            renderer.renderEntityInPlace(entity, state, partialTicks);
        }
        return state;
    }

    /** Unchanged policy from 1.21.1 WorldRendererMixin.rtxremix$expandWaterOcclusionRebuildMargin. */
    @Inject(method = "setBlocksDirty(IIIIII)V", at = @At("HEAD"), cancellable = true)
    private void rtxremix$expandWaterOcclusionRebuildMargin(
            int minX, int minY, int minZ, int maxX, int maxY, int maxZ, CallbackInfo ci) {
        if (!MinecraftRuntime.isRtxEnabled()) {
            return;
        }
        int radius = Math.max(1, BlockQuadEmitter.getWaterTopOcclusionRadius());
        int minSectionX = SectionPos.blockToSectionCoord(minX - radius);
        int minSectionY = SectionPos.blockToSectionCoord(minY - 1);
        int minSectionZ = SectionPos.blockToSectionCoord(minZ - radius);
        int maxSectionX = SectionPos.blockToSectionCoord(maxX + radius);
        int maxSectionY = SectionPos.blockToSectionCoord(maxY + 1);
        int maxSectionZ = SectionPos.blockToSectionCoord(maxZ + radius);
        for (int sectionZ = minSectionZ; sectionZ <= maxSectionZ; sectionZ++) {
            for (int sectionX = minSectionX; sectionX <= maxSectionX; sectionX++) {
                for (int sectionY = minSectionY; sectionY <= maxSectionY; sectionY++) {
                    setSectionDirty(sectionX, sectionY, sectionZ);
                }
            }
        }
        ci.cancel();
    }

    /** Unchanged policy; BuiltChunkStorageSectionAccess must now flag through SectionUpdateTracker. */
    @Inject(method = "setSectionDirtyWithNeighbors(III)V", at = @At("HEAD"), cancellable = true)
    private void rtxremix$filterChunkLoadReflags(int cx, int sy, int cz, CallbackInfo ci) {
        if (!MinecraftRuntime.isRtxEnabled() || !NeighbourReflagFilter.ENABLED || levelRenderer.viewArea() == null) {
            return;
        }
        ((BuiltChunkStorageSectionAccess) levelRenderer.viewArea()).rtxremix$flagLoadedSection(cx, sy, cz);
        ci.cancel();
    }

    /** Vanilla's region cache is a local of extract(); its snapshots are released once compileSections has scheduled them. */
    @WrapOperation(method = "extract", at = @At(value = "NEW", target = "()Lnet/minecraft/client/renderer/chunk/RenderRegionCache;"))
    private RenderRegionCache rtxremix$captureFrameRegionBuilder(Operation<RenderRegionCache> original) {
        RenderRegionCache builder = original.call();
        rtxremix$frameRegionBuilder = builder;
        return builder;
    }

    /**
     * Drops the frame cache's own snapshot references once extraction is done.
     * Every region created this frame already retained its 27 copies in its
     * constructor, so the scheduled compiles keep them alive until they release.
     */
    @Inject(method = "extract", at = @At("RETURN"))
    private void rtxremix$releaseFrameRegionBuilderAtReturn(CallbackInfo ci) {
        rtxremix$releaseFrameRegionBuilder();
    }

    private void rtxremix$releaseFrameRegionBuilder() {
        RenderRegionCache builder = rtxremix$frameRegionBuilder;
        rtxremix$frameRegionBuilder = null;
        if (builder != null) {
            ((RegionBuilderRelease) builder).rtxremix$releaseSnapshots();
        }
    }

    /**
     * Compiles, for the capture, dirty sections of the full-detail volume that vanilla's
     * section updates just skipped because its visibility walk did not reach them in the
     * frustum (see {@link OffscreenSectionCompiles}). Runs right after vanilla's loop, with
     * the same frame region cache, so its compiles share this frame's snapshots and are
     * released with them.
     */
    @Inject(
            method = "extract",
            at = @At(
                    value = "INVOKE_STRING",
                    target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
                    args = "ldc=entities"))
    private void rtxremix$compileOffscreenSections(
            DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
        if (!OffscreenSectionSweep.ENABLED || !MinecraftRuntime.isRemixWorldRendering()) {
            return;
        }
        RenderRegionCache cache = rtxremix$frameRegionBuilder;
        ClientLevel clientLevel = level;
        ViewArea viewArea = levelRenderer.viewArea();
        SectionRenderDispatcher dispatcher = levelRenderer.sectionRenderDispatcher();
        LevelExtractor self = (LevelExtractor) (Object) this;
        if (cache == null || clientLevel == null || viewArea == null || dispatcher == null
                || self.sectionUpdateTracker == null) {
            return;
        }
        try (ProfileScope ignored = ProfileScope.begin("LevelExtractor.offscreenSectionCompiles")) {
            Vec3 cameraPos = camera.position();
            OffscreenSectionCompiles.schedule(
                    clientLevel, viewArea, dispatcher, self.sectionUpdateTracker, cache,
                    SectionPos.blockToSectionCoord(Mth.floor(cameraPos.x)),
                    SectionPos.blockToSectionCoord(Mth.floor(cameraPos.y)),
                    SectionPos.blockToSectionCoord(Mth.floor(cameraPos.z)));
        }
    }

    /** Port of WorldRendererMixin.rtxremix$iterateBlockEntityChunks. */
    @Redirect(
            method = {
                    // Vanilla's signature, and the one of a loader that passes the frustum along.
                    "extractVisibleBlockEntities(Lnet/minecraft/client/Camera;F"
                            + "Lnet/minecraft/client/renderer/state/level/LevelRenderState;)V",
                    "extractVisibleBlockEntities(Lnet/minecraft/client/Camera;F"
                            + "Lnet/minecraft/client/renderer/state/level/LevelRenderState;"
                            + "Lnet/minecraft/client/renderer/culling/Frustum;)V"
            },
            at = @At(value = "INVOKE",
                    target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;iterator()Lit/unimi/dsi/fastutil/objects/ObjectListIterator;",
                    remap = false),
            require = 0)
    private ObjectListIterator<SectionRenderDispatcher.RenderSection> rtxremix$iterateBlockEntityChunks(
            ObjectArrayList<SectionRenderDispatcher.RenderSection> chunks) {
        if (!MinecraftRuntime.isRemixWorldRendering()) {
            return chunks.iterator();
        }
        int visibleChunks = chunks.size();
        int blockEntityChunks = 0;
        for (int i = 0; i < visibleChunks; i++) {
            SectionRenderDispatcher.RenderSection chunk = chunks.get(i);
            if (chunk instanceof ChunkBuilderBlockEntityAccess access && access.rtxremix$hasBlockEntities()) {
                if (blockEntityChunks == rtxremix$blockEntityChunks.length) {
                    rtxremix$blockEntityChunks = Arrays.copyOf(
                            rtxremix$blockEntityChunks,
                            rtxremix$blockEntityChunks.length + (rtxremix$blockEntityChunks.length >> 1));
                }
                rtxremix$blockEntityChunks[blockEntityChunks++] = chunk;
            }
        }
        if (blockEntityChunks < rtxremix$blockEntityChunkBufferUsed) {
            Arrays.fill(rtxremix$blockEntityChunks, blockEntityChunks, rtxremix$blockEntityChunkBufferUsed, null);
        }
        rtxremix$blockEntityChunkBufferUsed = blockEntityChunks;
        ProfileScope.plot("Java.WorldRenderer.blockEntityChunks", blockEntityChunks);
        ProfileScope.plot("Java.WorldRenderer.blockEntityChunkScan", visibleChunks);
        return rtxremix$blockEntityChunkIterator.reset(rtxremix$blockEntityChunks, blockEntityChunks);
    }
}
