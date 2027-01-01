/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.InstanceCategoryBit;
import com.nvidia.rtxremix.InstanceInfoBlendEXT;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.Transform;
import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.TerrainMaterialSet;
import com.nvidia.rtxremix.core.terrain.TerrainProfile;
import com.nvidia.rtxremix.core.terrain.TerrainSectionData;
import com.nvidia.rtxremix.core.terrain.TerrainSectionSnapshot;
import com.nvidia.rtxremix.core.terrain.lod.FarColumnDetail;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.minecraft.asset.RemixInstance;
import com.nvidia.rtxremix.minecraft.asset.RemixInstanceStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshStore;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionMeshData;
import com.nvidia.rtxremix.minecraft.util.LongObjectMap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

/**
 * Loader-neutral owner of chunk-column mesh building and retained publication.
 *
 * <p>Workers only merge CPU buffers. All native creation, activation, rollback,
 * resurrection, and retirement remains on the calling render thread.
 */
public final class ColumnPublicationOrchestrator {
    private static final int DEFAULT_MESH_BUILD_THREADS = Math.max(1,
            Math.min(4, Runtime.getRuntime().availableProcessors() / 4));
    private static final int MESH_BUILD_THREADS = Math.max(1,
            Integer.getInteger("rtxremix.chunk.meshBuildThreads", DEFAULT_MESH_BUILD_THREADS));
    private static final int MAX_PENDING = Math.max(2, Math.min(16,
            Integer.getInteger("rtxremix.chunk.maxPendingBuilds", MESH_BUILD_THREADS * 2)));
    private static final long DEFAULT_MAX_PENDING_MESH_BYTES = 256L * 1024L * 1024L;
    private static final long MAX_PENDING_MESH_BYTES = Math.max(64L * 1024L * 1024L,
            Long.getLong("rtxremix.chunk.maxPendingMeshBytes", DEFAULT_MAX_PENDING_MESH_BYTES));
    private static final long INSTALL_TIME_BUDGET_NS = Math.max(250_000L,
            Long.getLong("rtxremix.chunk.installBudgetNs", 2_000_000L));
    private static final int MAX_INSTALLED_COLUMNS_PER_FRAME = Math.max(1,
            Integer.getInteger("rtxremix.chunk.maxInstalledColumnsPerFrame", MAX_PENDING));
    private static final int COLUMN_STREAM_SETTLE_FRAMES = Math.max(0,
            Integer.getInteger("rtxremix.chunk.columnStreamSettleFrames", 4));
    private static final int COLUMN_STREAM_MAX_WAIT_FRAMES = Math.max(
            COLUMN_STREAM_SETTLE_FRAMES,
            Integer.getInteger("rtxremix.chunk.columnStreamMaxWaitFrames", 30));
    private static final int DIAGNOSTICS_REFRESH_FRAMES = 8;
    /** Byte reservation for a far-mesh build before its real size is known. */
    private static final long LOD_ESTIMATED_BYTES = 64L * 1024L;

    /** Told when a loaded column starts or stops showing anything, render thread only. */
    public interface PresenceListener {
        void presenceChanged(int cx, int cz, boolean showing);

        /**
         * A showing column switched representation or its far mesh's heights
         * changed, so the edges it offers neighbours changed.
         */
        default void edgesChanged(int cx, int cz) {
        }
    }

    /**
     * Heights of columns the loaded terrain does not have, from the extended
     * horizon, so a far mesh at the edge of the loaded area meets the horizon
     * beside it instead of dropping a deep wall into it. Render thread only.
     */
    public interface ExternalHeights {
        ExternalHeights NONE = new ExternalHeights() {
            @Override public int[] heightsOf(int cx, int cz) { return null; }
            @Override public int[] solidHeightsOf(int cx, int cz) { return null; }
        };

        /** Top heights, water surfaces included, or null. */
        int[] heightsOf(int cx, int cz);

        /** Solid ground heights, the bed under water, or null. */
        int[] solidHeightsOf(int cx, int cz);
    }

    /** Which banded full-detail pages the occlusion cull keeps out of the scene. */
    public interface BandCulling {
        BandCulling NONE = (cx, cz, band) -> false;

        boolean isBandCulled(int cx, int cz, int band);
    }

    private final TerrainState terrain;
    private final RenderOrigin renderOrigin;
    private final BlockMeshBuilder meshBuilder;
    private final LodColumnBuilder lodBuilder = new LodColumnBuilder();
    private final Reporter reporter;
    /** Sections per full-detail page band; 0 builds whole-column pages. */
    private int bandSections;
    private BandCulling bandCulling = BandCulling.NONE;
    private PresenceListener presenceListener;
    private ExternalHeights externalHeights = ExternalHeights.NONE;
    /** API of the install pass in progress, for visibility changes made inside it. */
    private RemixAPI installApi;

    // Far-terrain zone, pushed by the owner once per frame.
    private boolean farZoneActive;
    private boolean zoneConfigured;
    /** Distance fade end in blocks; far meshes wholly past it drop their canopy. */
    private float canopyCutoffBlocks = Float.POSITIVE_INFINITY;
    private int zoneCx;
    private int zoneCz;
    private int zoneFullChunks;
    private int lodColumnsShown;
    private long lodTrianglesShown;
    // Columns whose plants the wind moves: those within this many blocks of the camera's chunk.
    private final WindSway wind = new WindSway();
    private int swayingClusters;
    private int swayRadius;
    private int swayCx;
    private int swayCz;
    private final LongObjectMap<ColumnRenderState> renderColumns =
            new LongObjectMap<ColumnRenderState>();
    private final TerrainNativeCallStats nativeCallStats = new TerrainNativeCallStats();
    private final TerrainAssetRetirementQueue retirementQueue =
            new TerrainAssetRetirementQueue(nativeCallStats);
    private final ArrayList<ColumnRenderState> dirtyBuildScratch =
            new ArrayList<ColumnRenderState>();
    private final ConcurrentLinkedQueue<MeshBuildResult> readyQueue =
            new ConcurrentLinkedQueue<MeshBuildResult>();
    private final AtomicInteger pendingResults = new AtomicInteger();
    private final AtomicLong pendingMeshBytes = new AtomicLong();
    private final ExecutorService meshBuildExecutor;

    private MeshInstallCursor activeInstall;
    private int epoch;
    private long frame;
    private int retainedPageCount;
    private boolean retainedInstancesHidden;
    private int diagnosticsRefreshCountdown;
    private Diagnostics diagnostics = Diagnostics.EMPTY;

    public ColumnPublicationOrchestrator(TerrainState terrain, RenderOrigin renderOrigin) {
        this(terrain, renderOrigin, new BlockMeshBuilder(), Reporter.NONE);
    }

    /** @param renderOrigin origin that every page instance is submitted relative to */
    public ColumnPublicationOrchestrator(
            TerrainState terrain, RenderOrigin renderOrigin, Reporter reporter) {
        this(terrain, renderOrigin, new BlockMeshBuilder(), reporter);
    }

    ColumnPublicationOrchestrator(
            TerrainState terrain,
            RenderOrigin renderOrigin,
            BlockMeshBuilder meshBuilder,
            Reporter reporter) {
        this.terrain = terrain;
        this.renderOrigin = renderOrigin;
        this.meshBuilder = meshBuilder;
        this.reporter = reporter == null ? Reporter.NONE : reporter;
        final AtomicInteger threadNumber = new AtomicInteger();
        meshBuildExecutor = Executors.newFixedThreadPool(MESH_BUILD_THREADS,
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable task) {
                        Thread thread = new Thread(task,
                                "RTX Remix mesh builder " + threadNumber.incrementAndGet());
                        thread.setDaemon(true);
                        thread.setPriority(Math.max(
                                Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
                        return thread;
                    }
                });
    }

    public void beginFrame(long terrainFrame) {
        frame = terrainFrame;
        nativeCallStats.beginFrame();
    }

    public TerrainNativeCallStats nativeCallStats() {
        return nativeCallStats;
    }

    public int pendingBuilds() {
        return pendingResults.get();
    }

    public long pendingMeshBytes() {
        return pendingMeshBytes.get();
    }

    public int readyMeshes() {
        return countCompletedBuilds();
    }

    public int pendingRetirements() {
        return retirementQueue.pendingRetirements();
    }

    public long pendingRetirementBytes() {
        return retirementQueue.pendingRetirementBytes();
    }

    public boolean retirementBackpressured() {
        return retirementQueue.retirementBackpressured();
    }

    public void drainRetirements() {
        retirementQueue.drainFrame();
    }

    public void markColumnDirty(int cx, int cz, int categoryMask, boolean immediate) {
        markDirty(cx, cz, categoryMask, immediate);
    }

    /**
     * Splits full-detail pages into bands of this many sections so the occlusion
     * cull can hide each band. Applies to builds submitted from now on.
     */
    public void setBandSections(int sections) {
        bandSections = Math.max(0, sections);
    }

    public void setBandCulling(BandCulling culling) {
        bandCulling = culling == null ? BandCulling.NONE : culling;
    }

    public void setPresenceListener(PresenceListener listener) {
        presenceListener = listener;
    }

    public void setExternalHeights(ExternalHeights heights) {
        externalHeights = heights == null ? ExternalHeights.NONE : heights;
    }

    /**
     * The external heights of a column changed: far meshes beside it that cut
     * their seams against them re-mesh.
     */
    public void externalHeightsChanged(int cx, int cz) {
        ColumnRenderState self = renderColumns.get(packChunkKey(cx, cz));
        if (self != null && self.showLod) return; // neighbours use its far mesh
        markLodNeighbourDirty(cx, cz - 1);
        markLodNeighbourDirty(cx, cz + 1);
        markLodNeighbourDirty(cx - 1, cz);
        markLodNeighbourDirty(cx + 1, cz);
    }

    /** Whether a loaded column shows anything: full-detail pages or its far mesh. */
    public boolean isColumnShowing(int cx, int cz) {
        ColumnRenderState state = renderColumns.get(packChunkKey(cx, cz));
        return state != null && isPublished(state);
    }

    /** Top heights of a loaded column's last far mesh, or null. */
    int[] lodHeightsOf(int cx, int cz) {
        ColumnRenderState state = renderColumns.get(packChunkKey(cx, cz));
        return state != null && state.showLod ? state.lodHeights : null;
    }

    /** Solid ground heights of a loaded column's last far mesh, or null. */
    int[] lodSolidHeightsOf(int cx, int cz) {
        ColumnRenderState state = renderColumns.get(packChunkKey(cx, cz));
        return state != null && state.showLod ? state.lodSolidHeights : null;
    }

    /** Retires an instance someone else owned through this frame-paced queue. */
    void retireInstance(com.nvidia.rtxremix.minecraft.asset.RemixInstance instance) {
        retirementQueue.retire(instance);
    }

    private void notifyPresence(ColumnRenderState state) {
        boolean showing = isPublished(state);
        if (showing == state.presenceReported) return;
        state.presenceReported = showing;
        if (presenceListener != null) presenceListener.presenceChanged(state.cx, state.cz, showing);
    }

    /** Columns currently showing their far mesh, as of the last diagnostics refresh. */
    public int lodColumnsShown() {
        return lodColumnsShown;
    }

    /** Triangles of the far meshes in the scene, as of the last diagnostics refresh. */
    public long lodTrianglesShown() {
        return lodTrianglesShown;
    }

    /** Whether a column's far mesh is what the scene shows, so its lights are left out. */
    public boolean isShowingFarMesh(int cx, int cz) {
        ColumnRenderState state = renderColumns.get(packChunkKey(cx, cz));
        return state != null && state.showLod;
    }

    /**
     * Applies the frame's far-terrain zone. Only a camera chunk, radius or
     * on/off change walks the columns; each column then switches representation
     * with hysteresis, and only once the target representation is installed.
     */
    public void updateZones(boolean farActive, int cameraCx, int cameraCz, int fullChunks,
                            RemixAPI api) {
        if (zoneConfigured && farActive == farZoneActive && cameraCx == zoneCx
                && cameraCz == zoneCz && fullChunks == zoneFullChunks) {
            return;
        }
        zoneConfigured = true;
        farZoneActive = farActive;
        zoneCx = cameraCx;
        zoneCz = cameraCz;
        zoneFullChunks = fullChunks;
        for (ColumnRenderState state : renderColumns.values()) {
            int distance = FarTerrainZone.distanceChunks(state.cx, state.cz, cameraCx, cameraCz);
            boolean wants = farActive
                    && FarTerrainZone.wantsFarMesh(state.wantsLod, distance, fullChunks);
            if (wants != state.wantsLod) {
                state.wantsLod = wants;
                if (!wants && state.fullRetired) {
                    // Coming back into full detail: rebuild ahead of streaming work.
                    state.urgentBuild = true;
                    state.settleUntilFrame = frame;
                }
            }
            if ((state.lodPublished || state.lodBuildInFlight)
                    && lodDetail(state.cx, state.cz) != state.lodBuiltDetail) {
                // The camera or the fade moved the column across a detail
                // distance; the current far mesh shows until the new one lands.
                state.lodDirty = true;
            }
            updateRepresentation(state, api);
        }
    }

    /**
     * Sets the distance fade's end in blocks. Far meshes lying wholly past it
     * are built without their canopy ({@link FarColumnDetail}); a change
     * re-walks the columns at the next {@link #updateZones}.
     */
    public void setCanopyCutoff(float blocks) {
        float cutoff = FarColumnDetail.CANOPY_FADE ? blocks : Float.POSITIVE_INFINITY;
        if (Float.compare(cutoff, canopyCutoffBlocks) == 0) return;
        canopyCutoffBlocks = cutoff;
        zoneConfigured = false;
    }

    /** The {@link FarColumnDetail} flags of a far mesh built now for {@code (cx, cz)}. */
    private int lodDetail(int cx, int cz) {
        return FarColumnDetail.flags(cx - zoneCx, cz - zoneCz, canopyCutoffBlocks,
                FarColumnDetail.flatWaterCutoffBlocks());
    }

    WindSway wind() {
        return wind;
    }

    /**
     * Moves the wind's clusters near the camera for this frame. A column entering or
     * leaving the wind's reach rebuilds only its cutout pages, and shows the old
     * ones until the new are installed. Call after every visibility change.
     */
    void updateWind(int cameraCx, int cameraCz, RemixAPI api) {
        int radius = WindSway.radiusBlocks(WindSway.getMode());
        if (radius != swayRadius || cameraCx != swayCx || cameraCz != swayCz) {
            swayRadius = radius;
            swayCx = cameraCx;
            swayCz = cameraCz;
            for (ColumnRenderState state : renderColumns.values()) {
                boolean wants = wantsSway(state.cx, state.cz, state.sway);
                if (wants == state.sway) continue;
                state.sway = wants;
                if (state.dirtyMask == 0) state.dirtySinceFrame = frame;
                state.dirtyMask |= 1 << TerrainCategory.CUTOUT;
            }
        }
        swayingClusters = 0;
        if (radius == 0 || retainedInstancesHidden || api == null) return;
        int reach = radius / 16 + 2;
        for (int cz = cameraCz - reach; cz <= cameraCz + reach; cz++) {
            for (int cx = cameraCx - reach; cx <= cameraCx + reach; cx++) {
                ColumnRenderState state = renderColumns.get(packChunkKey(cx, cz));
                if (state == null) continue;
                for (int i = 0; i < state.activePages.size(); i++) {
                    InstalledMeshPage page = state.activePages.get(i);
                    if (page.windTransform == null || page.hidden || page.instance.isDeletedFast()) continue;
                    wind.pose(page.cluster, cx * 16, cz * 16, renderOrigin, page.windTransform);
                    page.instance.setTransform(page.windTransform);
                    page.instance.drawFast(api);
                    swayingClusters++;
                }
            }
        }
    }

    /** Clusters the wind moved this frame. */
    int swayingClusters() {
        return swayingClusters;
    }

    /** Whether plants in the column move; a column that already does keeps on one chunk further out. */
    private boolean wantsSway(int cx, int cz, boolean already) {
        return swayRadius > 0 && FarColumnDetail.nearestBlocks(cx - swayCx, cz - swayCz)
                <= swayRadius + (already ? 16 : 0);
    }

    /** Re-applies page visibility for one column after its culled bands changed. */
    public void refreshColumnVisibility(int cx, int cz, RemixAPI api) {
        ColumnRenderState state = renderColumns.get(packChunkKey(cx, cz));
        if (state != null) applyColumnVisibility(state, api);
    }

    /**
     * Installs one translated section capture into canonical terrain state and
     * schedules only the column categories whose mesh content changed.
     */
    public SectionUpdate applySection(TerrainSectionData capture) {
        int cx = capture.sectionX();
        int sy = capture.sectionY();
        int cz = capture.sectionZ();
        TerrainState.SectionEntry current = terrain.addSection(
                cx, sy, cz, hashCapture(capture), capture.meshData(),
                capture.topFaceMask(), capture.bottomFaceMask(),
                capture.eastFaceMask(), capture.westFaceMask(),
                capture.southFaceMask(), capture.northFaceMask(),
                capture.opacityBitmap());
        TerrainState.SectionEntry previous;
        if (current == null) {
            current = terrain.findSection(cx, sy, cz);
            previous = current;
        } else {
            previous = terrain.getReplacedEntry();
            markDirty(
                    cx,
                    cz,
                    categoryDifferenceMask(
                            previous != null ? previous.data : null,
                            current.data),
                    previous != null);
        }
        return new SectionUpdate(previous, current);
    }

    public void removeColumn(int cx, int cz) {
        ColumnRenderState state = renderColumns.remove(packChunkKey(cx, cz));
        if (state == null) return;
        TerrainEdits.forget(cx, cz);
        if (state.presenceReported) {
            state.presenceReported = false;
            if (presenceListener != null) presenceListener.presenceChanged(cx, cz, false);
        }
        for (InstalledMeshPage page : state.activePages) {
            retirementQueue.retire(page.instance);
        }
        retainedPageCount -= state.activePages.size();
        state.activePages.clear();
        retireLodPages(state);
        state.dirtyMask = 0;
        state.generation++;
        if (state.lodHeights != null) {
            // Neighbour skirts were cut to this column's surface; it is gone.
            markLodNeighbourDirty(cx, cz - 1);
            markLodNeighbourDirty(cx, cz + 1);
            markLodNeighbourDirty(cx - 1, cz);
            markLodNeighbourDirty(cx + 1, cz);
        }
    }

    public void submitDirtyBuilds(
            TerrainMaterialSet materials, int playerCx, int playerCz) {
        dirtyBuildScratch.clear();
        for (ColumnRenderState state : renderColumns.values()) {
            if (farMeshWanted(state)) {
                // Far columns build only their simplified mesh; full-detail work
                // stays pending in dirtyMask until the column comes back.
                if (state.lodDirty && !state.lodBuildInFlight
                        && frame >= state.lodSettleUntilFrame) {
                    dirtyBuildScratch.add(state);
                }
                continue;
            }
            boolean streamSettled = frame >= state.settleUntilFrame;
            boolean maxWaitElapsed = state.dirtySinceFrame != Long.MIN_VALUE
                    && frame - state.dirtySinceFrame >= COLUMN_STREAM_MAX_WAIT_FRAMES;
            if (state.dirtyMask != 0 && !state.buildInFlight
                    && (state.urgentBuild || streamSettled || maxWaitElapsed)) {
                dirtyBuildScratch.add(state);
            }
        }
        java.util.Collections.sort(dirtyBuildScratch,
                new java.util.Comparator<ColumnRenderState>() {
                    @Override
                    public int compare(ColumnRenderState left, ColumnRenderState right) {
                        boolean leftPublished = isPublished(left);
                        boolean rightPublished = isPublished(right);
                        if (leftPublished != rightPublished) {
                            return leftPublished ? 1 : -1;
                        }
                        int distanceOrder = Long.compare(
                                columnDistanceSq(left, playerCx, playerCz),
                                columnDistanceSq(right, playerCx, playerCz));
                        return distanceOrder != 0
                                ? distanceOrder : Long.compare(left.key, right.key);
                    }
                });

        final int currentEpoch = epoch;
        for (final ColumnRenderState state : dirtyBuildScratch) {
            if (pendingResults.get() >= MAX_PENDING) break;
            TerrainState.ChunkColumn column = terrain.findColumn(state.cx, state.cz);
            if (column == null || column.isEmpty()) continue;
            if (farMeshWanted(state)) {
                submitLodBuild(state, column, materials, currentEpoch);
                continue;
            }

            final List<TerrainSectionSnapshot> snapshots = terrain.createSnapshot(column);
            int[] fingerprints = columnCategoryFingerprints(snapshots);
            final boolean sway = state.sway;
            // The same quads are laid out differently, so the two never count as equal.
            if (sway && fingerprints[TerrainCategory.CUTOUT] != 0) {
                fingerprints[TerrainCategory.CUTOUT] = ~fingerprints[TerrainCategory.CUTOUT];
            }
            int requestedMask = state.dirtyMask;
            int buildMask = requestedMask;
            if (state.hasPublishedState) {
                for (int category = 0; category < TerrainCategory.COUNT; category++) {
                    int bit = 1 << category;
                    if ((buildMask & bit) != 0
                            && state.categoryFingerprints[category] == fingerprints[category]) {
                        buildMask &= ~bit;
                    }
                }
            }
            if (buildMask == 0) {
                state.dirtyMask &= ~requestedMask;
                clearDirtyTimingIfClean(state);
                state.hasPublishedState = true;
                notifyPresence(state);
                if (state.fullRetired) {
                    // Nothing to rebuild: the column has no full-detail geometry.
                    state.fullRetired = false;
                    updateRepresentation(state, installApi);
                }
                continue;
            }

            long estimatedBytes = estimateSnapshotMeshBytes(snapshots, buildMask);
            long currentPendingBytes = pendingMeshBytes.get();
            if (currentPendingBytes > 0
                    && estimatedBytes > MAX_PENDING_MESH_BYTES - currentPendingBytes) {
                continue;
            }

            int generation = state.generation;
            final int submittedMask = buildMask;
            final MeshBuildResult result = new MeshBuildResult(
                    state, generation, submittedMask, fingerprints,
                    currentEpoch, estimatedBytes);
            result.restoresFull = state.fullRetired;
            final int bands = bandSections;
            retainSnapshots(snapshots);
            state.dirtyMask &= ~requestedMask;
            clearDirtyTimingIfClean(state);
            state.buildInFlight = true;
            result.edits = state.edits;
            pendingResults.incrementAndGet();
            pendingMeshBytes.addAndGet(estimatedBytes);
            try {
                readyQueue.add(result);
                meshBuildExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            result.pages = meshBuilder.buildColumnMesh(
                                    state.cx, state.cz, snapshots, submittedMask, materials,
                                    bands, sway);
                            long actualBytes = estimatePageBytes(result.pages);
                            long reservedBytes = result.accountedBytes;
                            result.accountedBytes = actualBytes;
                            pendingMeshBytes.addAndGet(actualBytes - reservedBytes);
                        } catch (Throwable failure) {
                            disposePages(result.pages);
                            result.pages = null;
                            result.failure = failure;
                        } finally {
                            releaseSnapshots(snapshots);
                            result.complete = true;
                        }
                    }
                });
            } catch (RuntimeException failure) {
                releaseSnapshots(snapshots);
                readyQueue.remove(result);
                state.buildInFlight = false;
                markBuildRetry(state, submittedMask);
                pendingResults.decrementAndGet();
                pendingMeshBytes.addAndGet(-estimatedBytes);
                throw failure;
            } catch (Error failure) {
                releaseSnapshots(snapshots);
                readyQueue.remove(result);
                state.buildInFlight = false;
                markBuildRetry(state, submittedMask);
                pendingResults.decrementAndGet();
                pendingMeshBytes.addAndGet(-estimatedBytes);
                throw failure;
            }
        }
        dirtyBuildScratch.clear();
    }

    public void installReadyMeshes(RemixAPI api) {
        installApi = api;
        long deadline = System.nanoTime() + INSTALL_TIME_BUDGET_NS;
        int installedColumns = 0;
        while (installedColumns < MAX_INSTALLED_COLUMNS_PER_FRAME) {
            if (activeInstall == null) {
                if (retirementQueue.retirementBytesBackpressured()) return;
                MeshBuildResult result = pollCompletedBuild();
                if (result == null) return;
                pendingResults.decrementAndGet();
                if (result.failure != null) {
                    pendingMeshBytes.addAndGet(-result.accountedBytes);
                    markForRebuildIfLive(result, true);
                    reporter.error("Background mesh build failed", result.failure);
                    continue;
                }
                if (isStale(result)) {
                    disposePages(result.pages);
                    pendingMeshBytes.addAndGet(-result.accountedBytes);
                    markForRebuildIfLive(result, false);
                    continue;
                }
                activeInstall = new MeshInstallCursor(result);
            }

            MeshInstallCursor cursor = activeInstall;
            if (cursor.rollbackFailed) {
                abortInstall(cursor);
                activeInstall = null;
                return;
            }
            if (cursor.abortRequested || isStale(cursor.result)) {
                cursor.abortRequested = true;
                boolean attemptedRollback = rollbackNextActiveInstallPage(cursor, api);
                if (cursor.rollbackFailed) {
                    abortInstall(cursor);
                    activeInstall = null;
                    return;
                }
                if (cursor.nextActivation == 0) {
                    abortInstall(cursor);
                    activeInstall = null;
                }
                if (attemptedRollback && System.nanoTime() >= deadline) return;
                continue;
            }

            boolean attemptedNativePage;
            if (!cursor.staged) {
                attemptedNativePage = installNextPage(cursor, api);
                if (!cursor.failed && cursor.nextPage >= cursor.result.pages.length) {
                    cursor.staged = true;
                }
            } else {
                attemptedNativePage = activateNextPage(cursor, api);
            }
            if (cursor.failed) {
                cursor.abortRequested = true;
                if (cursor.nextActivation == 0) {
                    abortInstall(cursor);
                    activeInstall = null;
                }
                return;
            }
            if (cursor.staged && cursor.nextActivation >= cursor.installedPages.size()) {
                finishInstall(cursor);
                activeInstall = null;
                installedColumns++;
            }
            if (attemptedNativePage && System.nanoTime() >= deadline) return;
        }
    }

    private boolean installNextPage(MeshInstallCursor cursor, RemixAPI api) {
        MeshBuildResult result = cursor.result;
        BlockMeshBuilder.MeshPage[] pages = result.pages;
        while (cursor.nextPage < pages.length) {
            int pageIndex = cursor.nextPage++;
            BlockMeshBuilder.MeshPage pendingPage = pages[pageIndex];
            if (pendingPage == null) continue;
            int category = pendingPage.category();
            RemixMesh pendingMesh = pendingPage.mesh();
            int categoryFlags = category == TerrainCategory.OVERLAY
                    ? InstanceCategoryBit.DECAL_STATIC : 0;
            RemixMesh mesh = null;
            RemixInstance instance = null;
            try {
                try (TerrainProfile.Scope scope = TerrainProfile.begin("createMesh")) {
                    scope.meshCategory(category);
                    mesh = RemixMeshStore.get().create(pendingMesh);
                    nativeCallStats.pageCreated(mesh);
                }
                pages[pageIndex] = null;
                instance = new RemixInstance(mesh)
                        .setCategoryFlags(categoryFlags | InstanceCategoryBit.HIDDEN)
                        .setBlendExt(blendExtForCategory(category))
                        .setDoubleSided(true);
                try (TerrainProfile.Scope scope = TerrainProfile.begin("createInstance")) {
                    scope.meshCategory(category);
                    RemixInstanceStore.get().create(instance);
                    submitPage(result.owner, instance, api);
                    nativeCallStats.instanceAdded();
                }
                cursor.installedPages.add(new InstalledMeshPage(
                        instance, category, categoryFlags, pendingPage.band(), result.lod,
                        pendingPage.cluster()));
            } catch (RuntimeException failure) {
                failInstallPage(cursor, pages, pageIndex, pendingMesh, mesh, instance, category,
                        failure);
            } catch (Error failure) {
                failInstallPage(cursor, pages, pageIndex, pendingMesh, mesh, instance, category,
                        failure);
            }
            return true;
        }
        return false;
    }

    private void failInstallPage(
            MeshInstallCursor cursor, BlockMeshBuilder.MeshPage[] pages, int pageIndex,
            RemixMesh pendingMesh, RemixMesh mesh, RemixInstance instance, int category,
            Throwable failure) {
        reporter.error("Native terrain install failed for category " + category, failure);
        cursor.failed = true;
        if (instance != null) {
            retirementQueue.retire(instance);
        } else if (mesh != null && !mesh.isDeleted()) {
            retirementQueue.retire(mesh);
        } else {
            pendingMesh.disposeData();
        }
        pages[pageIndex] = null;
    }

    private boolean activateNextPage(MeshInstallCursor cursor, RemixAPI api) {
        if (cursor.nextActivation >= cursor.installedPages.size()) return false;
        InstalledMeshPage page = cursor.installedPages.get(cursor.nextActivation++);
        try (TerrainProfile.Scope scope = TerrainProfile.begin("activateTerrainPage")) {
            scope.meshCategory(page.category);
            page.instance.setCategoryFlags(page.categoryFlags);
            if (pageVisible(cursor.result.owner, page, true)) {
                submitPage(cursor.result.owner, page.instance, api);
            } else {
                // Not shown yet: an occlusion-culled band, or the representation
                // the column does not show. finishInstall swaps it in atomically.
                page.instance.hideFromScene(api);
                page.hidden = true;
            }
        } catch (RuntimeException failure) {
            reporter.error(
                    "Native terrain activation failed for category " + page.category, failure);
            cursor.failed = true;
        } catch (Error failure) {
            reporter.error(
                    "Native terrain activation failed for category " + page.category, failure);
            cursor.failed = true;
        }
        return true;
    }

    private boolean rollbackNextActiveInstallPage(MeshInstallCursor cursor, RemixAPI api) {
        if (!cursor.staged || cursor.nextActivation == 0) return false;
        InstalledMeshPage page = cursor.installedPages.get(cursor.nextActivation - 1);
        try (TerrainProfile.Scope scope = TerrainProfile.begin("hideTerrainPage")) {
            scope.meshCategory(page.category);
            page.instance.setCategoryFlags(page.categoryFlags | InstanceCategoryBit.HIDDEN);
            submitPage(cursor.result.owner, page.instance, api);
            cursor.nextActivation--;
        } catch (RuntimeException failure) {
            reporter.error(
                    "Failed to hide staged terrain page for category " + page.category, failure);
            cursor.rollbackFailed = true;
        } catch (Error failure) {
            reporter.error(
                    "Failed to hide staged terrain page for category " + page.category, failure);
            cursor.rollbackFailed = true;
        }
        return true;
    }

    private void finishInstall(MeshInstallCursor cursor) {
        MeshBuildResult result = cursor.result;
        ColumnRenderState owner = result.owner;
        if (result.lod) {
            finishLodInstall(cursor);
            return;
        }
        int categoryMask = result.categoryMask;
        Iterator<InstalledMeshPage> oldPages = owner.activePages.iterator();
        while (oldPages.hasNext()) {
            InstalledMeshPage page = oldPages.next();
            if ((categoryMask & (1 << page.category)) == 0) continue;
            oldPages.remove();
            retainedPageCount--;
            retirementQueue.retire(page.instance);
        }
        owner.activePages.addAll(cursor.installedPages);
        retainedPageCount += cursor.installedPages.size();
        for (int category = 0; category < TerrainCategory.COUNT; category++) {
            if ((categoryMask & (1 << category)) != 0) {
                owner.categoryFingerprints[category] = result.categoryFingerprints[category];
            }
        }
        owner.hasPublishedState = true;
        owner.buildInFlight = false;
        TerrainEdits.published(owner.cx, owner.cz, result.edits);
        if (result.restoresFull) owner.fullRetired = false;
        pendingMeshBytes.addAndGet(-result.accountedBytes);
        // Re-sync pages whose band was culled or revealed while they were staged,
        // then switch from the far mesh if this build brought the column back.
        applyColumnVisibility(owner, installApi);
        updateRepresentation(owner, installApi);
        notifyPresence(owner);
    }

    /** Replaces the column's far mesh in one step; the new pages were staged hidden. */
    private void finishLodInstall(MeshInstallCursor cursor) {
        MeshBuildResult result = cursor.result;
        ColumnRenderState owner = result.owner;
        retireLodPages(owner);
        owner.lodPages.addAll(cursor.installedPages);
        retainedPageCount += cursor.installedPages.size();
        owner.lodPublished = true;
        owner.lodBuildInFlight = false;
        owner.lodTriangles = result.lodTriangles;
        int[] previousHeights = owner.lodHeights;
        int[] previousSolid = owner.lodSolidHeights;
        owner.lodHeights = result.lodHeights;
        owner.lodSolidHeights = result.lodSolidHeights;
        if (owner.showLod && presenceListener != null
                && (!Arrays.equals(previousHeights, owner.lodHeights)
                        || !Arrays.equals(previousSolid, owner.lodSolidHeights))) {
            presenceListener.edgesChanged(owner.cx, owner.cz);
        }
        remeshNeighboursOnEdgeChange(owner, previousHeights);
        pendingMeshBytes.addAndGet(-result.accountedBytes);
        applyColumnVisibility(owner, installApi);
        updateRepresentation(owner, installApi);
        notifyPresence(owner);
    }

    // --- representation and visibility ---

    private boolean farMeshWanted(ColumnRenderState state) {
        return farZoneActive && state.wantsLod;
    }

    private static boolean isPublished(ColumnRenderState state) {
        return state.hasPublishedState || state.lodPublished;
    }

    /**
     * Chooses what the column shows. A switch happens only when the target
     * representation is installed, so a column never shows both or neither;
     * full detail stays up until a current far mesh exists. Once the far mesh is
     * shown in the far zone the full pages are retired, and rebuilt on return.
     */
    private void updateRepresentation(ColumnRenderState state, RemixAPI api) {
        boolean wantLod = farMeshWanted(state);
        boolean fullReady = state.hasPublishedState && !state.fullRetired;
        boolean lodReady = state.lodPublished;
        boolean showLod;
        if (wantLod) {
            boolean lodCurrent = !state.lodDirty && !state.lodBuildInFlight;
            if (lodReady && (lodCurrent || !fullReady)) {
                showLod = true;
            } else if (fullReady) {
                showLod = false;
            } else {
                showLod = state.showLod;
            }
        } else {
            showLod = !fullReady && lodReady;
        }
        if (showLod != state.showLod) {
            state.showLod = showLod;
            applyColumnVisibility(state, api);
            // Neighbouring far meshes choose their skirt depth from what this
            // column shows, so they rebuild when it switches representation.
            markLodNeighbourDirty(state.cx, state.cz - 1);
            markLodNeighbourDirty(state.cx, state.cz + 1);
            markLodNeighbourDirty(state.cx - 1, state.cz);
            markLodNeighbourDirty(state.cx + 1, state.cz);
            if (presenceListener != null) presenceListener.edgesChanged(state.cx, state.cz);
        }
        if (state.showLod && wantLod && fullReady && !state.buildInFlight
                && !state.activePages.isEmpty()) {
            retireFullPages(state);
        }
        if (!farZoneActive && !state.showLod && !state.lodPages.isEmpty()
                && !state.lodBuildInFlight) {
            retireLodPages(state);
            state.lodPublished = false;
            state.lodDirty = true;
        }
    }

    /** Drops a far column's full-detail pages; everything is rebuilt when it returns. */
    private void retireFullPages(ColumnRenderState state) {
        for (InstalledMeshPage page : state.activePages) {
            retirementQueue.retire(page.instance);
        }
        retainedPageCount -= state.activePages.size();
        state.activePages.clear();
        Arrays.fill(state.categoryFingerprints, 0);
        state.fullRetired = true;
        if (state.dirtyMask == 0) state.dirtySinceFrame = frame;
        state.dirtyMask |= BlockMeshBuilder.ALL_CATEGORY_MASK;
        state.settleUntilFrame = frame;
    }

    private void retireLodPages(ColumnRenderState state) {
        for (InstalledMeshPage page : state.lodPages) {
            retirementQueue.retire(page.instance);
        }
        retainedPageCount -= state.lodPages.size();
        state.lodPages.clear();
        state.lodTriangles = 0;
    }

    /**
     * Far-mesh resolution by distance past the full-detail radius: block
     * resolution for the first 20 chunks, so the far surface keeps the shape of
     * the terrain instead of two- and four-block steps, and half resolution only
     * at the horizon. Greedy merging keeps block resolution cheap. The mesher
     * keeps columns of different factors watertight.
     */
    static int lodDownsample(int chunksBeyondFullDetail) {
        return chunksBeyondFullDetail <= 20 ? 1 : 2;
    }

    /**
     * The top heights just outside the column, north, south, west, east, from
     * the neighbours' last far meshes; null where a neighbour has none yet.
     */
    private int[][] neighbourEdges(ColumnRenderState state) {
        int[][] edges = new int[8][];
        for (int side = 0; side < 4; side++) {
            int ncx = state.cx + (side == 2 ? -1 : side == 3 ? 1 : 0);
            int ncz = state.cz + (side == 0 ? -1 : side == 1 ? 1 : 0);
            int[] tops = neighbourHeights(ncx, ncz, false);
            int[] solid = tops == LodColumnBuilder.ABSENT_EDGE ? tops
                    : tops == null ? null : neighbourHeights(ncx, ncz, true);
            edges[side] = facingEdge(tops, side);
            edges[4 + side] = facingEdge(solid, side);
        }
        return edges;
    }

    /** The neighbour's cells touching this column on {@code side}; markers and null pass through. */
    private static int[] facingEdge(int[] heights, int side) {
        if (heights == null || heights == LodColumnBuilder.ABSENT_EDGE) return heights;
        return switch (side) {
            case 0 -> row(heights, 15);
            case 1 -> row(heights, 0);
            case 2 -> column(heights, 15);
            default -> column(heights, 0);
        };
    }

    /**
     * A neighbour's far-mesh top heights, only while it shows its far mesh. A
     * neighbour drawn in full detail can expose caves, cliffs and overhangs below
     * its surface, so the edge facing it is treated as unknown and drops a deep
     * skirt instead of stopping at that surface, which left the far column's
     * hollow inside visible as sky-coloured holes.
     */
    private int[] neighbourHeights(int cx, int cz, boolean solid) {
        ColumnRenderState neighbour = renderColumns.get(packChunkKey(cx, cz));
        if (neighbour != null && neighbour.showLod) {
            return solid ? neighbour.lodSolidHeights : neighbour.lodHeights;
        }
        // Full detail, not loaded, or not showing yet: the horizon's heights there
        // when it has them.
        int[] external = solid ? externalHeights.solidHeightsOf(cx, cz)
                : externalHeights.heightsOf(cx, cz);
        if (external != null) return external;
        // Full detail with unknown heights: a deep skirt its surface hides. Nothing
        // there: a skirt down to the column's own lowest ground.
        if (neighbour != null && isPublished(neighbour)) return null;
        return solid ? null : LodColumnBuilder.ABSENT_EDGE;
    }

    private static int[] row(int[] heights, int z) {
        return Arrays.copyOfRange(heights, z * 16, z * 16 + 16);
    }

    private static int[] column(int[] heights, int x) {
        int[] out = new int[16];
        for (int z = 0; z < 16; z++) out[z] = heights[z * 16 + x];
        return out;
    }

    /** Re-meshes the neighbours whose skirts were cut against an edge that changed. */
    private void remeshNeighboursOnEdgeChange(ColumnRenderState state, int[] previous) {
        int[] current = state.lodHeights;
        if (current == null) return;
        if (previous == null || !Arrays.equals(row(previous, 0), row(current, 0))) {
            markLodNeighbourDirty(state.cx, state.cz - 1);
        }
        if (previous == null || !Arrays.equals(row(previous, 15), row(current, 15))) {
            markLodNeighbourDirty(state.cx, state.cz + 1);
        }
        if (previous == null || !Arrays.equals(column(previous, 0), column(current, 0))) {
            markLodNeighbourDirty(state.cx - 1, state.cz);
        }
        if (previous == null || !Arrays.equals(column(previous, 15), column(current, 15))) {
            markLodNeighbourDirty(state.cx + 1, state.cz);
        }
    }

    private void markLodNeighbourDirty(int cx, int cz) {
        ColumnRenderState neighbour = renderColumns.get(packChunkKey(cx, cz));
        if (neighbour == null || !neighbour.lodPublished) return;
        neighbour.lodDirty = true;
        neighbour.lodSettleUntilFrame = frame + COLUMN_STREAM_SETTLE_FRAMES;
    }

    private boolean pageVisible(ColumnRenderState state, InstalledMeshPage page, boolean staging) {
        if (page.lod) return !staging && state.showLod;
        return !state.showLod && !bandCulling.isBandCulled(state.cx, state.cz, page.band);
    }

    private void applyColumnVisibility(ColumnRenderState state, RemixAPI api) {
        for (int i = 0; i < state.activePages.size(); i++) {
            InstalledMeshPage page = state.activePages.get(i);
            setPageVisible(state, page, pageVisible(state, page, false), api);
        }
        for (int i = 0; i < state.lodPages.size(); i++) {
            InstalledMeshPage page = state.lodPages.get(i);
            setPageVisible(state, page, pageVisible(state, page, false), api);
        }
    }

    /**
     * Adds or removes one retained instance. While every instance is hidden
     * only the intent is recorded; {@link #resubmitHiddenInstances} honours it.
     */
    private void setPageVisible(
            ColumnRenderState state, InstalledMeshPage page, boolean visible, RemixAPI api) {
        if (page.hidden == !visible) return;
        page.hidden = !visible;
        if (retainedInstancesHidden || api == null) return;
        RemixInstance instance = page.instance;
        if (instance == null || instance.isDeletedFast()) return;
        if (visible) {
            submitPage(state, instance, api);
        } else {
            instance.hideFromScene(api);
        }
    }

    private void abortInstall(MeshInstallCursor cursor) {
        MeshBuildResult result = cursor.result;
        for (InstalledMeshPage page : cursor.installedPages) {
            retirementQueue.retire(page.instance);
        }
        disposePages(result.pages);
        pendingMeshBytes.addAndGet(-result.accountedBytes);
        markForRebuildIfLive(result, cursor.failed || cursor.rollbackFailed);
    }

    public int resubmitHiddenInstances(RemixAPI api) {
        if (!retainedInstancesHidden) return 0;
        int drawCalls = 0;
        for (ColumnRenderState state : renderColumns.values()) {
            drawCalls += resubmitVisible(state, state.activePages, api);
            drawCalls += resubmitVisible(state, state.lodPages, api);
        }
        retainedInstancesHidden = false;
        return drawCalls;
    }

    private int resubmitVisible(
            ColumnRenderState state, List<InstalledMeshPage> pages, RemixAPI api) {
        int drawCalls = 0;
        for (int i = 0; i < pages.size(); i++) {
            InstalledMeshPage page = pages.get(i);
            RemixInstance instance = page.instance;
            if (!page.hidden && instance != null && !instance.isDeletedFast()) {
                submitPage(state, instance, api);
                drawCalls++;
            }
        }
        return drawCalls;
    }

    public void hideRetainedInstances(RemixAPI api) {
        if (api == null) return;
        for (ColumnRenderState state : renderColumns.values()) {
            for (InstalledMeshPage page : state.activePages) {
                RemixInstance instance = page.instance;
                if (instance != null && !instance.isDeletedFast()) {
                    instance.hideFromScene(api);
                }
            }
            for (InstalledMeshPage page : state.lodPages) {
                RemixInstance instance = page.instance;
                if (instance != null && !instance.isDeletedFast()) {
                    instance.hideFromScene(api);
                }
            }
        }
        rollbackActiveInstallPages(api);
        retainedInstancesHidden = true;
    }

    private void rollbackActiveInstallPages(RemixAPI api) {
        MeshInstallCursor cursor = activeInstall;
        if (cursor == null || !cursor.staged || cursor.nextActivation == 0) return;
        long deadline = System.nanoTime() + INSTALL_TIME_BUDGET_NS;
        while (rollbackNextActiveInstallPage(cursor, api)) {
            if (cursor.rollbackFailed || System.nanoTime() >= deadline) return;
        }
    }

    public Diagnostics diagnostics(int knownCaptureQueue) {
        if (diagnosticsRefreshCountdown > 0) {
            diagnosticsRefreshCountdown--;
            return diagnostics;
        }
        diagnosticsRefreshCountdown = DIAGNOSTICS_REFRESH_FRAMES - 1;
        int published = 0;
        int withGeometry = 0;
        int missing = 0;
        int missingSections = 0;
        int lodColumns = 0;
        long lodTriangles = 0;
        for (TerrainState.ChunkColumn column : terrain.columns()) {
            ColumnRenderState state =
                    renderColumns.get(packChunkKey(column.cx, column.cz));
            if (state != null && isPublished(state)) {
                published++;
                if (!state.activePages.isEmpty() || !state.lodPages.isEmpty()) withGeometry++;
                if (state.showLod) {
                    lodColumns++;
                    lodTriangles += state.lodTriangles;
                }
            } else {
                missing++;
                missingSections += column.sectionCount();
            }
        }
        lodColumnsShown = lodColumns;
        lodTrianglesShown = lodTriangles;
        diagnostics = new Diagnostics(
                published, withGeometry, missing, missingSections, retainedPageCount,
                pendingResults.get(), countCompletedBuilds(), knownCaptureQueue,
                pendingMeshBytes.get());
        return diagnostics;
    }

    public void clear() {
        epoch++;
        if (activeInstall != null) {
            abortInstall(activeInstall);
            activeInstall = null;
        }
        while (pendingResults.get() > 0) {
            MeshBuildResult stale = pollCompletedBuild();
            if (stale != null) {
                disposePages(stale.pages);
                pendingMeshBytes.addAndGet(-stale.accountedBytes);
                pendingResults.decrementAndGet();
            } else {
                LockSupport.parkNanos(100_000L);
            }
        }
        pendingMeshBytes.set(0);
        for (ColumnRenderState state : renderColumns.values()) {
            for (InstalledMeshPage page : state.activePages) {
                retirementQueue.retire(page.instance);
            }
            state.activePages.clear();
            for (InstalledMeshPage page : state.lodPages) {
                retirementQueue.retire(page.instance);
            }
            state.lodPages.clear();
        }
        renderColumns.clear();
        TerrainEdits.clear();
        zoneConfigured = false;
        lodColumnsShown = 0;
        lodTrianglesShown = 0;
        retainedPageCount = 0;
        retainedInstancesHidden = false;
        dirtyBuildScratch.clear();
        retirementQueue.clear();
        frame = 0;
        diagnostics = Diagnostics.EMPTY;
        diagnosticsRefreshCountdown = 0;
    }

    public void destroy() {
        clear();
        shutdown();
    }

    /** Stops the build workers after the owner has cleared world state. */
    public void shutdown() {
        meshBuildExecutor.shutdown();
    }

    public interface Reporter {
        Reporter NONE = new Reporter() {
            @Override
            public void error(String message, Throwable failure) {}
        };

        void error(String message, Throwable failure);
    }

    public static final class SectionUpdate {
        private final TerrainState.SectionEntry previous;
        private final TerrainState.SectionEntry current;

        SectionUpdate(
                TerrainState.SectionEntry previous,
                TerrainState.SectionEntry current) {
            this.previous = previous;
            this.current = current;
        }

        public TerrainState.SectionEntry previous() {
            return previous;
        }

        public TerrainState.SectionEntry current() {
            return current;
        }
    }

    private ColumnRenderState markDirty(
            int cx, int cz, int categoryMask, boolean immediate) {
        long key = packChunkKey(cx, cz);
        ColumnRenderState state = renderColumns.get(key);
        if (state == null) {
            state = new ColumnRenderState(key, cx, cz);
            state.sway = wantsSway(cx, cz, false);
            if (zoneConfigured && farZoneActive) {
                state.wantsLod = FarTerrainZone.startsFar(
                        FarTerrainZone.distanceChunks(cx, cz, zoneCx, zoneCz), zoneFullChunks);
            }
            renderColumns.put(key, state);
        }
        if (categoryMask == 0) {
            if (!state.buildInFlight && state.dirtyMask == 0) {
                state.hasPublishedState = true;
                notifyPresence(state);
            }
            return state;
        }
        // An edit to a column already on screen does not void the build in flight: that build is newer than
        // what shows, and a redstone clock that edits faster than a build installs would otherwise keep every
        // one of them off the screen. The dirty mask set below still rebuilds with the edit.
        if (!immediate || !state.hasPublishedState) state.generation++;
        state.edits++;
        TerrainEdits.captured(cx, cz, state.edits);
        state.lodDirty = true;
        state.lodSettleUntilFrame = frame + COLUMN_STREAM_SETTLE_FRAMES;
        if (state.dirtyMask == 0) state.dirtySinceFrame = frame;
        state.dirtyMask |= categoryMask;
        if (immediate && state.hasPublishedState) {
            state.urgentBuild = true;
            state.settleUntilFrame = frame;
        } else if (!state.urgentBuild) {
            state.settleUntilFrame = frame + COLUMN_STREAM_SETTLE_FRAMES;
        }
        return state;
    }

    private void markForRebuildIfLive(MeshBuildResult result, boolean urgent) {
        ColumnRenderState owner = result.owner;
        if (result.epoch != epoch || renderColumns.get(owner.key) != owner) return;
        if (result.lod) {
            owner.lodBuildInFlight = false;
            owner.lodDirty = true;
            if (!urgent) owner.lodSettleUntilFrame = frame + COLUMN_STREAM_SETTLE_FRAMES;
            return;
        }
        owner.buildInFlight = false;
        if (urgent) {
            markBuildRetry(owner, result.categoryMask);
            return;
        }
        if (owner.dirtyMask == 0) {
            owner.dirtySinceFrame = frame;
            owner.settleUntilFrame = frame + COLUMN_STREAM_SETTLE_FRAMES;
        }
        owner.dirtyMask |= result.categoryMask;
    }

    private void markBuildRetry(ColumnRenderState state, int categoryMask) {
        if (state.dirtyMask == 0) state.dirtySinceFrame = frame;
        state.dirtyMask |= categoryMask;
        state.urgentBuild = true;
        state.settleUntilFrame = frame;
    }

    private static void clearDirtyTimingIfClean(ColumnRenderState state) {
        if (state.dirtyMask != 0) return;
        state.urgentBuild = false;
        state.dirtySinceFrame = Long.MIN_VALUE;
        state.settleUntilFrame = 0;
    }

    private boolean isStale(MeshBuildResult result) {
        ColumnRenderState owner = result.owner;
        return result.epoch != epoch
                || renderColumns.get(owner.key) != owner
                || result.generation != owner.generation
                || terrain.findColumn(owner.cx, owner.cz) == null;
    }

    private MeshBuildResult pollCompletedBuild() {
        for (MeshBuildResult result : readyQueue) {
            if (result.complete && readyQueue.remove(result)) return result;
        }
        return null;
    }

    private int countCompletedBuilds() {
        int count = 0;
        for (MeshBuildResult result : readyQueue) {
            if (result.complete) count++;
        }
        return count;
    }

    private static int hashCapture(TerrainSectionData capture) {
        int hash = capture.meshData().contentHash();
        hash = 31 * hash + Long.hashCode(capture.topFaceMask());
        hash = 31 * hash + Long.hashCode(capture.bottomFaceMask());
        hash = 31 * hash + Long.hashCode(capture.eastFaceMask());
        hash = 31 * hash + Long.hashCode(capture.westFaceMask());
        hash = 31 * hash + Long.hashCode(capture.southFaceMask());
        hash = 31 * hash + Long.hashCode(capture.northFaceMask());
        return 31 * hash + Arrays.hashCode(capture.opacityBitmap());
    }

    public static int categoryDifferenceMask(Object previous, Object replacement) {
        SectionMeshData oldData =
                previous instanceof SectionMeshData ? (SectionMeshData) previous : null;
        SectionMeshData newData =
                replacement instanceof SectionMeshData ? (SectionMeshData) replacement : null;
        int mask = 0;
        for (int category = 0; category < TerrainCategory.COUNT; category++) {
            int oldHash = oldData != null ? oldData.categoryContentHash(category) : 0;
            int newHash = newData != null ? newData.categoryContentHash(category) : 0;
            if (oldHash != newHash) mask |= 1 << category;
        }
        return mask;
    }

    private static int[] columnCategoryFingerprints(
            List<TerrainSectionSnapshot> snapshots) {
        int[] fingerprints = new int[TerrainCategory.COUNT];
        boolean[] present = new boolean[TerrainCategory.COUNT];
        for (TerrainSectionSnapshot snapshot : snapshots) {
            if (!(snapshot.data() instanceof SectionMeshData)) continue;
            SectionMeshData data = (SectionMeshData) snapshot.data();
            for (int category = 0; category < TerrainCategory.COUNT; category++) {
                int sectionHash = data.categoryContentHash(category);
                if (sectionHash == 0) continue;
                if (!present[category]) {
                    fingerprints[category] = 1;
                    present[category] = true;
                }
                fingerprints[category] = 31 * fingerprints[category] + snapshot.yOff();
                fingerprints[category] = 31 * fingerprints[category] + sectionHash;
            }
        }
        for (int category = 0; category < TerrainCategory.COUNT; category++) {
            if (present[category] && fingerprints[category] == 0) {
                fingerprints[category] = 1;
            }
        }
        return fingerprints;
    }

    private static long estimateSnapshotMeshBytes(
            List<TerrainSectionSnapshot> snapshots, int categoryMask) {
        long bytes = 0;
        for (TerrainSectionSnapshot snapshot : snapshots) {
            if (!(snapshot.data() instanceof SectionMeshData)) continue;
            SectionMeshData data = (SectionMeshData) snapshot.data();
            for (int category = 0; category < TerrainCategory.COUNT; category++) {
                if ((categoryMask & (1 << category)) == 0) continue;
                long categoryBytes = data.categoryEstimatedMeshBytes(category);
                if (categoryBytes > Long.MAX_VALUE - bytes) return Long.MAX_VALUE;
                bytes += categoryBytes;
            }
        }
        return bytes;
    }

    private static void retainSnapshots(List<TerrainSectionSnapshot> snapshots) {
        for (TerrainSectionSnapshot snapshot : snapshots) {
            if (snapshot.data() instanceof SectionMeshData) {
                ((SectionMeshData) snapshot.data()).retain();
            }
        }
    }

    private static void releaseSnapshots(List<TerrainSectionSnapshot> snapshots) {
        for (TerrainSectionSnapshot snapshot : snapshots) {
            if (snapshot.data() instanceof SectionMeshData) {
                ((SectionMeshData) snapshot.data()).release();
            }
        }
    }

    private static void disposePages(BlockMeshBuilder.MeshPage[] pages) {
        if (pages == null) return;
        for (BlockMeshBuilder.MeshPage page : pages) {
            if (page != null) page.mesh().disposeData();
        }
    }

    private static long estimatePageBytes(BlockMeshBuilder.MeshPage[] pages) {
        long bytes = 0;
        if (pages == null) return bytes;
        for (BlockMeshBuilder.MeshPage page : pages) {
            if (page != null) bytes = Math.addExact(bytes, page.estimatedNativeBytes());
        }
        return bytes;
    }

    private static long columnDistanceSq(ColumnRenderState state, int cx, int cz) {
        long dx = (long) state.cx - cx;
        long dz = (long) state.cz - cz;
        return dx * dx + dz * dz;
    }

    private static long packChunkKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    static InstanceInfoBlendEXT blendExtForCategory(int category) {
        switch (category) {
            case TerrainCategory.CUTOUT:
                return InstanceInfoBlendEXT.textureTimesVertexColorAlphaTest(128);
            case TerrainCategory.OVERLAY:
                return InstanceInfoBlendEXT.textureTimesVertexColorAlphaBlend(1);
            default:
                return InstanceInfoBlendEXT.textureTimesVertexColor();
        }
    }

    /**
     * Submits a terrain page with its column's translation relative to the current
     * render origin, derived from the column coordinates at every submit. Page meshes
     * are column-local in X and Z and hold world Y.
     */
    private void submitPage(ColumnRenderState column, RemixInstance instance, RemixAPI api) {
        placeColumn(column.pageTransform, renderOrigin, column.cx, column.cz);
        instance.setTransform(column.pageTransform);
        instance.drawFast(api);
    }

    /** Sets a column's translation relative to {@code origin}. */
    static void placeColumn(Transform transform, RenderOrigin origin, int cx, int cz) {
        transform.setTranslation(
                origin.relativeX(cx * 16.0),
                origin.relativeY(0.0),
                origin.relativeZ(cz * 16.0));
    }

    private static final class ColumnRenderState {
        final long key;
        final int cx;
        final int cz;
        /**
         * Shared by every page instance of this column and set by
         * {@link ColumnPublicationOrchestrator#submitPage}.
         */
        final Transform pageTransform = Transform.identity();
        final List<InstalledMeshPage> activePages = new ArrayList<InstalledMeshPage>();
        final int[] categoryFingerprints = new int[TerrainCategory.COUNT];
        int generation;
        /** Changes captured so far, for {@link TerrainEdits}. */
        long edits;
        int dirtyMask;
        boolean buildInFlight;
        boolean hasPublishedState;
        boolean urgentBuild;
        long dirtySinceFrame = Long.MIN_VALUE;
        long settleUntilFrame;
        // Far-terrain representation.
        final List<InstalledMeshPage> lodPages = new ArrayList<InstalledMeshPage>();
        /** The zone decision, with hysteresis. */
        boolean wantsLod;
        /** What the scene shows: the far mesh, or the full-detail pages. */
        boolean showLod;
        boolean lodPublished;
        boolean lodDirty = true;
        boolean lodBuildInFlight;
        /** {@link FarColumnDetail} flags of the last far mesh submitted. */
        int lodBuiltDetail = FarColumnDetail.ALL;
        long lodSettleUntilFrame;
        int lodTriangles;
        /** Top heights of the last far mesh, which neighbours mesh their skirts against. */
        int[] lodHeights;
        int[] lodSolidHeights;
        /** The column's swaying quads belong in clusters of their own. */
        boolean sway;
        /** Full pages were dropped in the far zone and must be rebuilt before showing. */
        boolean fullRetired;
        /** What the presence listener was last told. */
        boolean presenceReported;

        ColumnRenderState(long key, int cx, int cz) {
            this.key = key;
            this.cx = cx;
            this.cz = cz;
        }
    }

    private static final class MeshBuildResult {
        final ColumnRenderState owner;
        final int generation;
        /** The owner's {@code edits} when this build was submitted. */
        long edits;
        final int categoryMask;
        final int[] categoryFingerprints;
        final int epoch;
        /** A far-mesh build rather than full-detail category pages. */
        final boolean lod;
        /** Submitted for a column whose full pages had been retired. */
        boolean restoresFull;
        volatile int lodTriangles;
        volatile int[] lodHeights;
        volatile int[] lodSolidHeights;
        volatile BlockMeshBuilder.MeshPage[] pages;
        volatile long accountedBytes;
        volatile Throwable failure;
        volatile boolean complete;

        MeshBuildResult(ColumnRenderState owner, int generation, int categoryMask,
                        int[] categoryFingerprints, int epoch, long estimatedBytes) {
            this(owner, generation, categoryMask, categoryFingerprints, epoch, estimatedBytes, false);
        }

        MeshBuildResult(ColumnRenderState owner, int generation, int categoryMask,
                        int[] categoryFingerprints, int epoch, long estimatedBytes, boolean lod) {
            this.lod = lod;
            this.owner = owner;
            this.generation = generation;
            this.categoryMask = categoryMask;
            this.categoryFingerprints = categoryFingerprints;
            this.epoch = epoch;
            this.accountedBytes = estimatedBytes;
        }
    }

    private static final class MeshInstallCursor {
        final MeshBuildResult result;
        final List<InstalledMeshPage> installedPages =
                new ArrayList<InstalledMeshPage>();
        int nextPage;
        int nextActivation;
        boolean staged;
        boolean failed;
        boolean abortRequested;
        boolean rollbackFailed;

        MeshInstallCursor(MeshBuildResult result) {
            this.result = result;
        }
    }

    private static final class InstalledMeshPage {
        final RemixInstance instance;
        final int category;
        final int categoryFlags;
        final int band;
        final boolean lod;
        final int cluster;
        /** Where the wind has the page's cluster now; null for a page it leaves alone. */
        final Transform windTransform;
        /** Out of the scene by choice (culled band or unshown representation). */
        boolean hidden;

        InstalledMeshPage(RemixInstance instance, int category, int categoryFlags) {
            this(instance, category, categoryFlags, BlockMeshBuilder.NO_BAND, false, WindSway.STILL);
        }

        InstalledMeshPage(RemixInstance instance, int category, int categoryFlags,
                          int band, boolean lod, int cluster) {
            this.instance = instance;
            this.category = category;
            this.categoryFlags = categoryFlags;
            this.band = band;
            this.lod = lod;
            this.cluster = cluster;
            this.windTransform = cluster == WindSway.STILL ? null : Transform.identity();
        }
    }

    /** Hands a far-mesh build of the column's current sections to a worker. */
    private void submitLodBuild(final ColumnRenderState state, TerrainState.ChunkColumn column,
                                final TerrainMaterialSet materials, int currentEpoch) {
        long currentPendingBytes = pendingMeshBytes.get();
        if (currentPendingBytes > 0
                && LOD_ESTIMATED_BYTES > MAX_PENDING_MESH_BYTES - currentPendingBytes) {
            return;
        }
        final List<TerrainSectionSnapshot> snapshots = terrain.createSnapshot(column);
        final int[][] edges = neighbourEdges(state);
        final int downsample = lodDownsample(
                FarTerrainZone.distanceChunks(state.cx, state.cz, zoneCx, zoneCz) - zoneFullChunks);
        final int detail = lodDetail(state.cx, state.cz);
        final MeshBuildResult result = new MeshBuildResult(
                state, state.generation, 0, new int[TerrainCategory.COUNT],
                currentEpoch, LOD_ESTIMATED_BYTES, true);
        retainSnapshots(snapshots);
        state.lodDirty = false;
        state.lodBuildInFlight = true;
        state.lodBuiltDetail = detail;
        pendingResults.incrementAndGet();
        pendingMeshBytes.addAndGet(LOD_ESTIMATED_BYTES);
        try {
            readyQueue.add(result);
            meshBuildExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        LodColumnBuilder.Result built = lodBuilder.build(
                                state.cx, state.cz, snapshots, edges, downsample, detail, materials);
                        result.pages = built.pages();
                        result.lodTriangles = built.triangles();
                        result.lodHeights = built.heights();
                        result.lodSolidHeights = built.solidHeights();
                        long actualBytes = estimatePageBytes(result.pages);
                        long reservedBytes = result.accountedBytes;
                        result.accountedBytes = actualBytes;
                        pendingMeshBytes.addAndGet(actualBytes - reservedBytes);
                    } catch (Throwable failure) {
                        disposePages(result.pages);
                        result.pages = null;
                        result.failure = failure;
                    } finally {
                        releaseSnapshots(snapshots);
                        result.complete = true;
                    }
                }
            });
        } catch (RuntimeException | Error failure) {
            releaseSnapshots(snapshots);
            readyQueue.remove(result);
            state.lodBuildInFlight = false;
            state.lodDirty = true;
            pendingResults.decrementAndGet();
            pendingMeshBytes.addAndGet(-LOD_ESTIMATED_BYTES);
            throw failure;
        }
    }

    /** Stable publication gauges consumed by loader-specific diagnostics. */
    public static final class Diagnostics {
        public static final Diagnostics EMPTY =
                new Diagnostics(0, 0, 0, 0, 0, 0, 0, 0, 0);
        private final int columnsPublished;
        private final int columnsWithGeometry;
        private final int columnsMissingGeometry;
        private final int missingGeometrySections;
        private final int retainedPages;
        private final int pendingBuilds;
        private final int readyMeshes;
        private final int captureQueue;
        private final long pendingMeshBytes;

        Diagnostics(int columnsPublished, int columnsWithGeometry,
                    int columnsMissingGeometry, int missingGeometrySections,
                    int retainedPages, int pendingBuilds, int readyMeshes,
                    int captureQueue, long pendingMeshBytes) {
            this.columnsPublished = columnsPublished;
            this.columnsWithGeometry = columnsWithGeometry;
            this.columnsMissingGeometry = columnsMissingGeometry;
            this.missingGeometrySections = missingGeometrySections;
            this.retainedPages = retainedPages;
            this.pendingBuilds = pendingBuilds;
            this.readyMeshes = readyMeshes;
            this.captureQueue = captureQueue;
            this.pendingMeshBytes = pendingMeshBytes;
        }

        public int columnsPublished() { return columnsPublished; }
        public int columnsWithGeometry() { return columnsWithGeometry; }
        public int columnsMissingGeometry() { return columnsMissingGeometry; }
        public int missingGeometrySections() { return missingGeometrySections; }
        public int retainedPages() { return retainedPages; }
        public int pendingBuilds() { return pendingBuilds; }
        public int readyMeshes() { return readyMeshes; }
        public int captureQueue() { return captureQueue; }
        public long pendingMeshBytes() { return pendingMeshBytes; }
    }
}
