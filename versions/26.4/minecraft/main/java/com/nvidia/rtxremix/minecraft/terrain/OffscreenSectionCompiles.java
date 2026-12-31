/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.minecraft.MinecraftTerrainHooks;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Compiles, for the capture, the dirty sections of the full-detail volume that vanilla's
 * visible-section walk did not reach this frame; the policy is {@link OffscreenSectionSweep}.
 *
 * <p>It runs in {@code LevelExtractor.extract} right after vanilla queued its own section
 * updates, so every dirty section still flagged is one vanilla skipped: off-screen,
 * unreached by the visibility walk, or waiting on its neighbours. Admitted sections are
 * compiled through the same loader hook and frame region cache as vanilla's, and their
 * rebuild flag is cleared as vanilla clears it. Vanilla's visible and drawn sets are not
 * touched. Sections outside the near radius and below their column's surface band are
 * skipped and left dirty for vanilla, so buried caves stay uncaptured until vanilla's own
 * walk reaches them. Render thread only; allocates only through vanilla's region snapshots.
 */
public final class OffscreenSectionCompiles {
    private static final OffscreenSectionSweep SWEEP = new OffscreenSectionSweep();
    private static final LowestSurface SURFACE = new LowestSurface();
    private static final int SCHEDULED = 1;
    private static final int SKIPPED = 0;
    private static final int BURIED = -1;

    private OffscreenSectionCompiles() {
    }

    public static void schedule(
            ClientLevel level,
            ViewArea viewArea,
            SectionRenderDispatcher dispatcher,
            SectionUpdateTracker tracker,
            RenderRegionCache cache,
            int cameraSectionX,
            int cameraSectionY,
            int cameraSectionZ) {
        int budget = OffscreenSectionSweep.admissions(
                dispatcher.getCompileQueueSize(),
                OffscreenSectionSweep.QUEUE_CAP,
                OffscreenSectionSweep.COMPILES_PER_FRAME);
        if (budget == 0) {
            return;
        }
        int radius = OffscreenSectionSweep.sweepRadius(
                FarTerrainZone.isActive(),
                FarTerrainZone.publishedFullDetailChunks(),
                viewArea.getViewDistance());
        SWEEP.configure(radius, viewArea.minSectionY(), viewArea.sectionCount());
        SWEEP.recenter(cameraSectionX, cameraSectionY, cameraSectionZ);

        SURFACE.level = level;
        int scan = Math.min(OffscreenSectionSweep.SCAN_PER_FRAME, SWEEP.length());
        int scheduled = 0;
        int buried = 0;
        try {
            for (int i = 0; i < scan && scheduled < budget; i++) {
                if (!SWEEP.advance()) {
                    continue;
                }
                int outcome = scheduleAt(level, viewArea, tracker, cache);
                if (outcome == SCHEDULED) {
                    scheduled++;
                } else if (outcome == BURIED) {
                    buried++;
                }
            }
        } finally {
            SURFACE.level = null;
        }
        OffscreenSectionSweep.recordScheduled(scheduled);
        OffscreenSectionSweep.recordSkippedBuried(buried);
    }

    /**
     * Admits the section under the sweep's cursor if it wants a compile: {@link #SCHEDULED}
     * if it did, {@link #BURIED} if the section waits below its surface band, else {@link #SKIPPED}.
     */
    private static int scheduleAt(
            ClientLevel level,
            ViewArea viewArea,
            SectionUpdateTracker tracker,
            RenderRegionCache cache) {
        int cx = SWEEP.x();
        int sy = SWEEP.y();
        int cz = SWEEP.z();
        long node = SectionPos.asLong(cx, sy, cz);
        SectionUpdateTracker.SectionDirtyState dirty = tracker.getDirtyState(node);
        if (dirty == null || !dirty.isDirty()) {
            return SKIPPED;
        }
        int bandBottom = Integer.MIN_VALUE;
        int dx = cx - SWEEP.centerX();
        int dy = sy - SWEEP.centerY();
        int dz = cz - SWEEP.centerZ();
        if (OffscreenSectionSweep.SURFACE_LIMIT
                && !OffscreenSectionSweep.isNear(dx, dy, dz, OffscreenSectionSweep.NEAR_RADIUS)) {
            bandBottom = SWEEP.surfaceBandBottom(cx, cz, SURFACE, OffscreenSectionSweep.SURFACE_DEPTH);
        }
        if (!OffscreenSectionSweep.inCaptureVolume(dx, dy, dz, OffscreenSectionSweep.NEAR_RADIUS, sy, bandBottom)) {
            return BURIED;
        }
        SectionRenderDispatcher.RenderSection section = viewArea.sections.getValue(cx, sy, cz);
        if (section == null || section.getSectionNode() != node) {
            return SKIPPED;
        }
        LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
        boolean loadedLit = chunk != null
                && level.getLightEngine().lightOnInColumn(SectionPos.getZeroNode(node));
        if (!loadedLit) {
            return SKIPPED;
        }
        SectionMesh mesh = section.getSectionMesh();
        boolean built = OffscreenSectionSweep.holdsBuiltMesh(
                mesh == CompiledSectionMesh.UNCOMPILED, mesh == CompiledSectionMesh.EMPTY);
        boolean onlyAir = isOnlyAir(chunk, sy);
        if (!OffscreenSectionSweep.wantsCompile(
                true,
                true,
                onlyAir,
                built,
                !built && !onlyAir && tracker.hasAllNeighbors(level, node))) {
            return SKIPPED;
        }
        MinecraftTerrainHooks.compileSectionAsync(section, cache.createRegion(level, node), level);
        dirty.setNotDirty();
        return SCHEDULED;
    }

    private static boolean isOnlyAir(LevelChunk chunk, int sy) {
        int index = chunk.getSectionIndexFromSectionY(sy);
        return index < 0 || index >= chunk.getSectionsCount() || chunk.getSection(index).hasOnlyAir();
    }

    /**
     * Lowest {@code WORLD_SURFACE} top block of a loaded client chunk, one reusable instance
     * so the sweep loop does not allocate. The level is set only for the duration of a sweep.
     */
    private static final class LowestSurface implements OffscreenSectionSweep.ColumnSurface {
        ClientLevel level;

        @Override
        public int lowestTopBlockY(int chunkX, int chunkZ) {
            ClientLevel current = level;
            LevelChunk chunk = current == null ? null : current.getChunkSource().getChunk(chunkX, chunkZ, false);
            if (chunk == null) {
                return OffscreenSectionSweep.NO_SURFACE;
            }
            int lowest = Integer.MAX_VALUE;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    lowest = Math.min(lowest, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
                }
            }
            return lowest;
        }
    }
}
