/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.BuiltChunkNeighbourhoodAccess;
import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkStorageSectionAccess;
import com.nvidia.rtxremix.minecraft.terrain.NeighbourReflagFilter;
import com.nvidia.rtxremix.minecraft.terrain.SkippedSectionRebuilds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Section-addressed access to vanilla's render-section slots.
 *
 * <p>Vanilla 26.3 keeps the slots in a {@code RotatingSectionStorage}, which re-origins only
 * the slots whose section changed when the camera crosses a section boundary, and keeps the
 * rebuild flags apart from the slots, in {@code LevelExtractor}'s {@code SectionUpdateTracker}.
 * A slot is resident for a section exactly when the storage returns it for that section.
 */
@Mixin(ViewArea.class)
public abstract class BuiltChunkStorageMixin implements BuiltChunkStorageSectionAccess {

    @Shadow
    protected abstract SectionRenderDispatcher.RenderSection getRenderSection(long sectionNode);

    @Shadow
    public abstract int minSectionY();

    @Shadow
    public abstract int sectionCount();

    /** The slot holding the section, or null unless a slot currently holds it. */
    private SectionRenderDispatcher.RenderSection rtxremix$residentSlot(int cx, int sy, int cz) {
        long node = SectionPos.asLong(cx, sy, cz);
        SectionRenderDispatcher.RenderSection slot = getRenderSection(node);
        return slot != null && slot.getSectionNode() == node ? slot : null;
    }

    /** Vanilla's rebuild flag for the section, or null outside the tracker's window. */
    private static SectionUpdateTracker.SectionDirtyState rtxremix$dirtyState(int cx, int sy, int cz) {
        SectionUpdateTracker tracker = Minecraft.getInstance().levelExtractor.sectionUpdateTracker;
        return tracker == null ? null : tracker.getDirtyState(SectionPos.asLong(cx, sy, cz));
    }

    /** Flags the section for rebuild the way a chunk or light update does: not player-caused. */
    private static void rtxremix$flag(int cx, int sy, int cz) {
        LevelExtractor extractor = Minecraft.getInstance().levelExtractor;
        if (extractor.sectionUpdateTracker != null) {
            extractor.setSectionDirty(cx, sy, cz);
        }
    }

    @Override
    public void rtxremix$scheduleRebuildIfResident(int cx, int sy, int cz) {
        if (rtxremix$residentSlot(cx, sy, cz) != null) {
            rtxremix$flag(cx, sy, cz);
        }
    }

    @Override
    public void rtxremix$flagLoadedSection(int cx, int sy, int cz) {
        if (!NeighbourReflagFilter.sectionInRange(sy, minSectionY(), sectionCount())) {
            return;
        }
        rtxremix$scheduleRebuildIfResident(cx, sy, cz);
        for (int k = 0; k < NeighbourReflagFilter.NEIGHBOUR_COUNT; k++) {
            int nx = cx + NeighbourReflagFilter.DX[k];
            int nz = cz + NeighbourReflagFilter.DZ[k];
            SectionRenderDispatcher.RenderSection slot = rtxremix$residentSlot(nx, sy, nz);
            boolean resident = slot != null;
            SectionUpdateTracker.SectionDirtyState dirty = resident ? rtxremix$dirtyState(nx, sy, nz) : null;
            boolean awaitingBuild = dirty != null && dirty.isDirty();
            int snapshotMask = resident ? ((BuiltChunkNeighbourhoodAccess) slot).rtxremix$snapshotMask() : 0;
            int loaderBit = NeighbourReflagFilter.bit(NeighbourReflagFilter.mirroredIndex(k));
            switch (NeighbourReflagFilter.decideNeighbour(resident, awaitingBuild, snapshotMask, loaderBit)) {
                case FLAG -> {
                    rtxremix$flag(nx, sy, nz);
                    NeighbourReflagFilter.recordKept();
                }
                case DROP_IN_SNAPSHOT -> SkippedSectionRebuilds.recordNeighbourInSnapshot();
                case SKIP_NOT_RESIDENT, SKIP_AWAITING_BUILD -> {
                }
            }
        }
    }

    @Override
    public void rtxremix$clearNeighbourSnapshotBits(int cx, int cz) {
        int bottomSection = minSectionY();
        int sectionCount = sectionCount();
        for (int k = 0; k < NeighbourReflagFilter.NEIGHBOUR_COUNT; k++) {
            int bit = NeighbourReflagFilter.bit(NeighbourReflagFilter.mirroredIndex(k));
            int neighbourX = cx + NeighbourReflagFilter.DX[k];
            int neighbourZ = cz + NeighbourReflagFilter.DZ[k];
            for (int row = 0; row < sectionCount; row++) {
                SectionRenderDispatcher.RenderSection slot = rtxremix$residentSlot(neighbourX, bottomSection + row, neighbourZ);
                if (slot != null) {
                    ((BuiltChunkNeighbourhoodAccess) slot).rtxremix$clearSnapshotBit(bit);
                }
            }
        }
    }
}
