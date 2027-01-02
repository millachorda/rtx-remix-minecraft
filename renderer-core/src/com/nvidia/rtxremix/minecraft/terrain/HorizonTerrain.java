/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.InstanceInfoBlendEXT;
import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.Transform;
import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.TerrainMaterialSet;
import com.nvidia.rtxremix.core.terrain.TerrainProfile;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonColumn;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonLook;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonPalette;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonRings;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonSource;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonStore;
import com.nvidia.rtxremix.core.terrain.lod.FarColumnDetail;
import com.nvidia.rtxremix.core.terrain.lod.FarSurfaceInput;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.minecraft.asset.RemixInstance;
import com.nvidia.rtxremix.minecraft.asset.RemixInstanceStore;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshStore;
import com.nvidia.rtxremix.minecraft.util.LongObjectMap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The extended horizon: surface-only columns past Minecraft's render distance,
 * in the far-terrain mesh's form, from a per-world cache that the integrated
 * server's saved chunks and the chunks the client sees fill.
 *
 * <p>Columns are wanted nearest ring first out to the horizon radius
 * ({@link HorizonRings}); their data comes from a {@link HorizonStore} loader
 * thread, a mesh thread builds each with {@link LodColumnBuilder} at the
 * distance's downsample, and the render thread installs at most a couple of
 * columns per frame under a time budget. A column steps aside, hidden but
 * kept, while the loaded terrain shows that column, so the two never overlap
 * and an unloading column is replaced without a gap; one that leaves the
 * horizon is retired with its data. The horizon also covers the corners inside
 * the render distance that Minecraft's round loading area leaves unloaded.
 * Seams against neighbours use their top and solid (bed under water) heights,
 * from horizon data or from a loaded column's far mesh; a neighbour with
 * neither gets a shallow lip, and the column is meshed again once the
 * neighbour's heights arrive or change. A column with no data is asked for
 * again with a growing delay, so a chunk saved later still fills its hole.
 * Until then a hole with known ground on two opposite sides shows the nearer
 * side continued across it ({@link #fillHoles}) rather than the sky.
 *
 * <p>Render thread only, except the mesh tasks, which see only what they are
 * handed.
 */
final class HorizonTerrain {

    /** Kill switch: {@code -Drtxremix.extendedHorizon=false} never shows the horizon. */
    static final boolean AVAILABLE =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.extendedHorizon"));
    private static final int MAX_OUTSTANDING_REQUESTS = 192;
    private static final int MAX_PENDING_MESHES = 4;
    private static final int MAX_INSTALLS_PER_FRAME = 2;
    private static final long INSTALL_BUDGET_NANOS = 1_000_000L;
    private static final long WALK_BUDGET_NANOS = 200_000L;
    private static final int MAX_RESULTS_PER_FRAME = 256;
    private static final int MAX_LOAD_SAMPLES_PER_FRAME = 4;
    private static final int MAX_UNLOAD_SAMPLES_PER_FRAME = 16;
    private static final int[] SIDE_DX = {0, 0, -1, 1};
    private static final int[] SIDE_DZ = {-1, 1, 0, 0};
    /** Frames before a column with no data is asked for again; doubles up to the max. */
    static final int MISSING_RETRY_FRAMES = 120;
    static final int MISSING_RETRY_MAX_FRAMES = 3600;
    private static final int MAX_RETRY_CHECKS_PER_FRAME = 16;
    /** Widest hole, in chunks, that is bridged; wider ones are where the known world ends. */
    static final int MAX_HOLE_CHUNKS = 12;
    private static final long HOLE_BUDGET_NANOS = 150_000L;
    /** Frames a column's mesh waits for neighbours whose data is on its way. */
    private static final int NEIGHBOUR_WAIT_FRAMES = 30;
    /** Least frames between recounts of the columns with no data, by ring. */
    private static final int COVERAGE_RECOUNT_FRAMES = 30;

    /** What the loaded terrain tells the horizon. */
    interface Loaded {
        boolean isColumnShowing(int cx, int cz);

        int[] lodHeightsOf(int cx, int cz);

        /** The solid ground of a loaded column's last far mesh, or null. */
        default int[] lodSolidHeightsOf(int cx, int cz) {
            return null;
        }

        /** A horizon column's heights changed; loaded far meshes beside it may re-mesh. */
        default void horizonHeightsChanged(int cx, int cz) {
        }

        void retire(RemixInstance instance);
    }

    interface Reporter {
        void error(String message, Throwable failure);
    }

    static final class Column {
        final long key;
        final int cx;
        final int cz;
        /** Shared by every page instance of this column and set by {@link HorizonTerrain#submitPage}. */
        final Transform pageTransform = Transform.identity();
        /** Data waiting to be meshed; dropped once handed to a mesh task. */
        HorizonColumn data;
        /** Top heights for neighbours' seams, {@link FarSurfaceInput#NO_SURFACE} where none. */
        int[] heights;
        /** Solid ground for neighbours' seams: the bed under water, the top elsewhere. */
        int[] solid;
        /** The neighbour edges of the last mesh submitted, to tell when they change. */
        int[][] meshedEdges;
        /** Frame the column first waited in the mesh queue, for {@link #NEIGHBOUR_WAIT_FRAMES}. */
        long queuedFrame = -1;
        long retryFrame;
        int retryDelay;
        boolean requested;
        boolean missing;
        /** A neighbour's surface shown in place of the column's own while that is missing; or null. */
        HorizonColumn borrowed;
        boolean meshQueued;
        boolean meshInFlight;
        int generation;
        int meshedDownsample;
        int wantedDownsample = 1;
        /** {@link FarColumnDetail} flags of the installed mesh and of the next one. */
        int meshedDetail = FarColumnDetail.ALL;
        int wantedDetail = FarColumnDetail.ALL;
        /** The loaded terrain shows this column. */
        boolean loadedShowing;
        final List<RemixInstance> pages = new ArrayList<>(2);
        boolean pagesVisible;

        Column(long key, int cx, int cz) {
            this.key = key;
            this.cx = cx;
            this.cz = cz;
        }
    }

    private static final class MeshTask {
        final Column owner;
        final int generation;
        final int downsample;
        final int detail;
        volatile LodColumnBuilder.Result result;
        volatile Throwable failure;

        MeshTask(Column owner, int generation, int downsample, int detail) {
            this.owner = owner;
            this.generation = generation;
            this.downsample = downsample;
            this.detail = detail;
        }
    }

    private final Loaded loaded;
    private final RenderOrigin renderOrigin;
    private final Reporter reporter;
    private final LodColumnBuilder builder = new LodColumnBuilder();
    private final LongObjectMap<Column> columns = new LongObjectMap<>();
    private final ArrayDeque<Column> meshQueue = new ArrayDeque<>();
    private final ArrayDeque<Long> loadSamples = new ArrayDeque<>();
    private final ArrayDeque<Column> missingQueue = new ArrayDeque<>();
    /** Missing columns to look at for {@link #fillHoles}. */
    private final ArrayDeque<Column> holes = new ArrayDeque<>();
    /** Holes waiting for the data of the column they continue, by its key. */
    private final Map<Long, List<Column>> borrowers = new HashMap<>();
    private long frame;
    private final ConcurrentLinkedQueue<MeshTask> ready = new ConcurrentLinkedQueue<>();
    private final AtomicInteger meshesInFlight = new AtomicInteger();
    private final HorizonRings.RingCursor cursor = new HorizonRings.RingCursor();
    private long[] releaseKeys = new long[0];
    private ExecutorService meshExecutor;

    private HorizonStore store;
    private HorizonSource source;
    private RemixAPI api;
    private volatile int lookEpoch;
    private boolean allHidden;

    private int radius;
    private int inner;
    private int fullDetail;
    private int view;
    private int cameraCx = Integer.MIN_VALUE;
    private int cameraCz = Integer.MIN_VALUE;
    private int unloadSamplesThisFrame;
    private int shownColumns;
    /** Distance fade end in blocks, past which columns drop their canopy; infinite keeps it. */
    private float canopyCutoffBlocks = Float.POSITIVE_INFINITY;
    private boolean detailChanged;
    private int[] missingPerRing = new int[0];
    private boolean coverageDirty = true;
    private long coverageFrame = Long.MIN_VALUE / 2;
    private int coveredRadius;

    /** @param renderOrigin origin that horizon pages are submitted relative to */
    HorizonTerrain(Loaded loaded, RenderOrigin renderOrigin, Reporter reporter) {
        this.loaded = loaded;
        this.renderOrigin = renderOrigin;
        this.reporter = reporter;
    }

    // --- stats ---

    /** Horizon columns in the scene now. */
    int shownColumns() {
        return shownColumns;
    }

    /**
     * The ring out to which the horizon is whole enough to show
     * ({@link HorizonRings#coveredRadius}); the horizon radius when it is, 0
     * when the horizon is off. Recounted at most every
     * {@link #COVERAGE_RECOUNT_FRAMES} frames after a column's data went
     * missing or arrived.
     */
    int coveredRadius() {
        return coveredRadius;
    }

    /**
     * Sets the distance fade's end in blocks. Columns lying wholly past it
     * are meshed without their canopy ({@link FarColumnDetail}); a change
     * re-meshes the columns whose detail it changes.
     */
    void setCanopyCutoff(float blocks) {
        float cutoff = FarColumnDetail.CANOPY_FADE ? blocks : Float.POSITIVE_INFINITY;
        if (Float.compare(cutoff, canopyCutoffBlocks) == 0) return;
        canopyCutoffBlocks = cutoff;
        detailChanged = true;
    }

    /** Columns answered from the on-disk cache this session. */
    long cacheHits() {
        return store == null ? 0L : store.cacheHits();
    }

    // --- per frame ---

    /**
     * @param settingChunks   the Extended Horizon setting, 0 for off
     * @param viewChunks      Minecraft's render distance
     * @param fullDetailChunks the radius whose columns are never horizon columns
     */
    void update(RemixAPI api, HorizonSource newSource, TerrainMaterialSet materials,
                int settingChunks, int viewChunks, int fullDetailChunks,
                int camCx, int camCz) {
        this.api = api;
        frame++;
        unloadSamplesThisFrame = 0;
        if (newSource != source) switchSource(newSource);
        int newRadius = AVAILABLE && store != null
                ? HorizonRings.effectiveRadius(settingChunks, viewChunks) : 0;
        int newInner = HorizonRings.innerDistance(viewChunks, fullDetailChunks);
        if (newRadius != radius || newInner != inner || fullDetailChunks != fullDetail
                || viewChunks != view || camCx != cameraCx || camCz != cameraCz || detailChanged) {
            detailChanged = false;
            radius = newRadius;
            inner = newInner;
            fullDetail = fullDetailChunks;
            view = viewChunks;
            cameraCx = camCx;
            cameraCz = camCz;
            rezone();
        }
        if (store == null) return;
        try (TerrainProfile.Scope scope = TerrainProfile.begin("horizon")) {
            drainResults();
            drainLoadSamples();
            retryMissing();
            fillHoles();
            if (radius > 0) walk();
            submitMeshes(materials);
            installReady();
            recountCoverage();
        }
    }

    private void recountCoverage() {
        if (!coverageDirty || frame - coverageFrame < COVERAGE_RECOUNT_FRAMES) return;
        coverageDirty = false;
        coverageFrame = frame;
        if (missingPerRing.length < radius + 1) missingPerRing = new int[radius + 1];
        Arrays.fill(missingPerRing, 0);
        for (Column column : columns.values()) {
            if (!column.missing) continue;
            int ring = HorizonRings.distance(column.cx, column.cz, cameraCx, cameraCz);
            if (ring < missingPerRing.length) missingPerRing[ring]++;
        }
        coveredRadius = HorizonRings.coveredRadius(missingPerRing, radius);
    }

    /** A column the client just loaded; it is sampled into the cache over the next frames. */
    void noteLoadedColumn(int cx, int cz) {
        if (store == null || !AVAILABLE) return;
        if (loadSamples.size() < 4096) loadSamples.add(key(cx, cz));
    }

    /** A loaded column about to leave the client; sampled now, while it is readable. */
    void onLoadedColumnLeaving(int cx, int cz) {
        if (store == null || !AVAILABLE || !store.isOpen()) return;
        if (unloadSamplesThisFrame >= MAX_UNLOAD_SAMPLES_PER_FRAME) return;
        unloadSamplesThisFrame++;
        sample(cx, cz);
    }

    /** The loaded terrain started or stopped showing a column. */
    void onLoadedPresence(int cx, int cz, boolean showing) {
        Column column = columns.get(key(cx, cz));
        if (column != null && column.loadedShowing != showing) {
            column.loadedShowing = showing;
            applyVisibility(column);
        }
        // Neighbours cut their seams against what shows here; re-mesh those that changed.
        refreshNeighbours(cx, cz);
    }

    /**
     * A loaded column switched between full detail and its far mesh, or its far
     * mesh's heights changed, while it kept showing: neighbours re-mesh if the
     * edges they were cut against changed.
     */
    void onLoadedEdgesChanged(int cx, int cz) {
        refreshNeighbours(cx, cz);
    }

    /** Top heights of a horizon column, shown or not, for loaded far meshes beside it; or null. */
    int[] heightsOf(int cx, int cz) {
        Column column = columns.get(key(cx, cz));
        return column == null ? null : column.heights;
    }

    /** Solid ground heights of a horizon column, as {@link #heightsOf}. */
    int[] solidHeightsOf(int cx, int cz) {
        Column column = columns.get(key(cx, cz));
        return column == null ? null : column.solid;
    }

    // --- test probes ---

    boolean hasColumn(int cx, int cz) {
        return columns.get(key(cx, cz)) != null;
    }

    boolean isMissing(int cx, int cz) {
        Column column = columns.get(key(cx, cz));
        return column != null && column.missing;
    }

    boolean isBridged(int cx, int cz) {
        Column column = columns.get(key(cx, cz));
        return column != null && column.borrowed != null;
    }

    boolean isLoadedShowing(int cx, int cz) {
        Column column = columns.get(key(cx, cz));
        return column != null && column.loadedShowing;
    }

    /** The neighbour edges a column would be meshed with now, as {@link LodColumnBuilder} takes them. */
    int[][] currentEdges(int cx, int cz) {
        Column column = columns.get(key(cx, cz));
        return column == null ? null : neighbourEdges(column);
    }

    // --- scene lifecycle ---

    int resubmit(RemixAPI api) {
        if (!allHidden) return 0;
        allHidden = false;
        int drawCalls = 0;
        for (Column column : columns.values()) {
            if (!column.pagesVisible) continue;
            for (RemixInstance instance : column.pages) {
                if (!instance.isDeletedFast()) {
                    submitPage(column, instance);
                    drawCalls++;
                }
            }
        }
        return drawCalls;
    }

    void hideAll(RemixAPI api) {
        if (api == null) return;
        for (Column column : columns.values()) {
            for (RemixInstance instance : column.pages) {
                if (!instance.isDeletedFast()) instance.hideFromScene(api);
            }
        }
        allHidden = true;
    }

    /** Retires every horizon mesh; the store stays open, so they come back from the cache. */
    void clear() {
        for (Column column : columns.values()) retirePages(column);
        columns.clear();
        meshQueue.clear();
        loadSamples.clear();
        missingQueue.clear();
        holes.clear();
        borrowers.clear();
        MeshTask task;
        while ((task = ready.poll()) != null) disposeResult(task.result);
        lookEpoch++;
        shownColumns = 0;
        allHidden = false;
        cameraCx = cameraCz = Integer.MIN_VALUE;
        radius = 0;
        coveredRadius = 0;
        coverageDirty = true;
    }

    void shutdown() {
        clear();
        switchSource(null);
        if (meshExecutor != null) meshExecutor.shutdown();
    }

    // --- internals ---

    private void switchSource(HorizonSource newSource) {
        clear();
        if (store != null) store.close();
        store = null;
        source = newSource;
        if (newSource != null && AVAILABLE) {
            store = new HorizonStore(newSource,
                    failure -> reporter.error("Extended horizon loader failed", failure));
        }
    }

    /** The camera chunk or the radii changed: release what left, re-target downsamples, restart the walk. */
    private void rezone() {
        int count = 0;
        if (releaseKeys.length < columns.size()) releaseKeys = new long[columns.size() * 2];
        for (Column column : columns.values()) {
            int distance = HorizonRings.distance(column.cx, column.cz, cameraCx, cameraCz);
            if (HorizonRings.releasedAt(column.cx - cameraCx, column.cz - cameraCz,
                    view, fullDetail, radius)) {
                releaseKeys[count++] = column.key;
                continue;
            }
            int downsample = HorizonRings.downsample(distance, fullDetail);
            column.wantedDownsample = downsample;
            column.wantedDetail = detail(column.cx, column.cz);
            if (!column.pages.isEmpty() && !column.missing && !column.requested
                    && column.data == null
                    && (downsample != column.meshedDownsample
                            || column.wantedDetail != column.meshedDetail)) {
                // Data was dropped after meshing; fetch it again for the new resolution.
                request(column);
            } else if (column.borrowed != null && (downsample != column.meshedDownsample
                    || column.wantedDetail != column.meshedDetail)) {
                column.data = column.borrowed;
                queueMesh(column);
            }
        }
        coverageDirty = true;
        for (int i = 0; i < count; i++) release(columns.get(releaseKeys[i]));
        if (radius > 0) {
            cursor.reset(cameraCx, cameraCz, HorizonRings.firstWantedRing(view, fullDetail), radius);
        }
    }

    /** The {@link FarColumnDetail} flags of a column at its distance from the camera now. */
    private int detail(int cx, int cz) {
        return FarColumnDetail.flags(cx - cameraCx, cz - cameraCz, canopyCutoffBlocks,
                FarColumnDetail.flatWaterCutoffBlocks());
    }

    private void release(Column column) {
        if (column == null) return;
        if (column.missing) coverageDirty = true;
        columns.remove(column.key);
        column.generation++;
        retirePages(column);
        if (store != null && column.requested) store.cancel(column.cx, column.cz);
    }

    private void walk() {
        long deadline = System.nanoTime() + WALK_BUDGET_NANOS;
        int steps = 0;
        while (!cursor.isDone()) {
            if (store.outstanding() >= MAX_OUTSTANDING_REQUESTS) return;
            if ((++steps & 31) == 0 && System.nanoTime() >= deadline) return;
            if (!cursor.next()) return;
            int cx = cursor.cx();
            int cz = cursor.cz();
            long key = key(cx, cz);
            if (columns.get(key) != null) continue;
            if (!HorizonRings.wantedAt(cx - cameraCx, cz - cameraCz, view, fullDetail, radius)) continue;
            Column column = new Column(key, cx, cz);
            int distance = HorizonRings.distance(cx, cz, cameraCx, cameraCz);
            column.wantedDownsample = HorizonRings.downsample(distance, fullDetail);
            column.wantedDetail = detail(cx, cz);
            column.loadedShowing = loaded.isColumnShowing(cx, cz);
            columns.put(key, column);
            request(column);
        }
    }

    private void request(Column column) {
        column.requested = true;
        store.request(column.cx, column.cz);
    }

    private void drainResults() {
        for (int i = 0; i < MAX_RESULTS_PER_FRAME; i++) {
            HorizonStore.Result result = store.poll();
            if (result == null) return;
            lend(result);
            Column column = columns.get(key(result.cx, result.cz));
            if (column == null) continue;
            boolean asked = column.requested;
            column.requested = false;
            if (result.column == null || result.column.isEmpty()) {
                if (!asked) continue; // it answered a hole beside it
                if (column.missing || column.pages.isEmpty() && column.heights == null
                        && column.data == null && !column.meshInFlight) {
                    markMissing(column);
                }
                continue;
            }
            accept(column, result.column);
        }
    }

    private void accept(Column column, HorizonColumn data) {
        if (column.missing) coverageDirty = true;
        column.missing = false;
        column.borrowed = null;
        column.retryDelay = 0;
        show(column, data);
    }

    /** Takes a surface for the column: its own, or while that is missing a borrowed one. */
    private void show(Column column, HorizonColumn data) {
        column.data = data;
        int[] heights = data.topHeightsAsInts(FarSurfaceInput.NO_SURFACE);
        int[] solid = solidHeights(data);
        boolean changed = !Arrays.equals(heights, column.heights) || !Arrays.equals(solid, column.solid);
        column.heights = heights;
        column.solid = solid;
        queueMesh(column);
        if (changed) {
            refreshNeighbours(column.cx, column.cz);
            loaded.horizonHeightsChanged(column.cx, column.cz);
        }
    }

    private void queueMesh(Column column) {
        if (!column.meshQueued) {
            column.meshQueued = true;
            column.queuedFrame = frame;
            meshQueue.add(column);
        }
    }

    /** The solid ground of each cell: the bed under water, else the top; none where not found. */
    static int[] solidHeights(HorizonColumn data) {
        int[] out = new int[HorizonColumn.CELLS];
        for (int i = 0; i < HorizonColumn.CELLS; i++) {
            short top = data.topHeight[i];
            short bed = data.floorHeight[i];
            if (top == HorizonColumn.NO_SURFACE) {
                out[i] = FarSurfaceInput.NO_SURFACE;
            } else if (bed != HorizonColumn.NO_SURFACE && bed < top) {
                out[i] = bed;
            } else {
                out[i] = top;
            }
        }
        return out;
    }

    /**
     * Re-meshes the horizon columns beside {@code (cx, cz)} whose seams were cut
     * against edges that are no longer what that column offers: a neighbour
     * that arrived, changed, or switched to or from the loaded terrain.
     */
    private void refreshNeighbours(int cx, int cz) {
        for (int side = 0; side < 4; side++) {
            Column neighbour = columns.get(key(cx - SIDE_DX[side], cz - SIDE_DZ[side]));
            if (neighbour == null || neighbour.meshedEdges == null
                    || neighbour.missing && neighbour.borrowed == null) {
                continue;
            }
            if (Arrays.deepEquals(neighbourEdges(neighbour), neighbour.meshedEdges)) continue;
            neighbour.meshedEdges = null; // one re-mesh, whatever else changes before it runs
            if (neighbour.borrowed != null) neighbour.data = neighbour.borrowed;
            if (neighbour.data != null) {
                queueMesh(neighbour);
            } else if (!neighbour.requested && store != null) {
                request(neighbour);
            }
        }
    }

    /** No data for the column now: it shows nothing and is asked for again later. */
    private void markMissing(Column column) {
        if (!column.missing) coverageDirty = true;
        column.missing = true;
        column.retryDelay = column.retryDelay == 0 ? MISSING_RETRY_FRAMES
                : Math.min(MISSING_RETRY_MAX_FRAMES, column.retryDelay * 2);
        column.retryFrame = frame + column.retryDelay;
        missingQueue.add(column);
        if (column.retryDelay == MISSING_RETRY_FRAMES && column.borrowed == null) holes.add(column);
    }

    /**
     * Looks at missing columns for a moment each frame. One with known ground on both sides along an axis, at most
     * {@link #MAX_HOLE_CHUNKS} apart, asks for the nearer side's surface to continue it. Past the edge of the known
     * world there is ground on one side only, so nothing is made up there.
     */
    private void fillHoles() {
        long deadline = System.nanoTime() + HOLE_BUDGET_NANOS;
        for (int i = 0, n = holes.size(); i < n; i++) {
            if ((i & 15) == 15 && System.nanoTime() >= deadline) return;
            if (store.outstanding() >= MAX_OUTSTANDING_REQUESTS) return;
            Column hole = holes.poll();
            if (columns.get(hole.key) != hole || !hole.missing || hole.borrowed != null) continue;
            int nearest = MAX_HOLE_CHUNKS;
            int dx = 0;
            int dz = 0;
            for (int axis = 0; axis < 4; axis += 2) {
                int before = knownGround(hole, axis);
                int after = before == 0 ? 0 : knownGround(hole, axis + 1);
                if (after == 0 || before + after - 1 > MAX_HOLE_CHUNKS) continue;
                int near = Math.min(before, after);
                if (near < nearest) {
                    nearest = near;
                    int side = before <= after ? axis : axis + 1;
                    dx = SIDE_DX[side] * near;
                    dz = SIDE_DZ[side] * near;
                }
            }
            if (dx == 0 && dz == 0) {
                holes.add(hole); // ground may still turn up beside it
                continue;
            }
            int fromCx = hole.cx + dx;
            int fromCz = hole.cz + dz;
            borrowers.computeIfAbsent(key(fromCx, fromCz), k -> new ArrayList<>()).add(hole);
            store.request(fromCx, fromCz);
        }
    }

    /** Chunks from a hole to the first column with ground of its own on {@code side}; 0 when none is near. */
    private int knownGround(Column hole, int side) {
        for (int distance = 1; distance <= MAX_HOLE_CHUNKS; distance++) {
            int cx = hole.cx + SIDE_DX[side] * distance;
            int cz = hole.cz + SIDE_DZ[side] * distance;
            Column column = columns.get(key(cx, cz));
            if (column != null && !column.missing && column.heights != null || loaded.isColumnShowing(cx, cz)) {
                return distance;
            }
        }
        return 0;
    }

    /** Gives an arrived surface to the holes that asked to continue it. */
    private void lend(HorizonStore.Result result) {
        List<Column> waiting = borrowers.isEmpty() ? null : borrowers.remove(key(result.cx, result.cz));
        if (waiting == null) return;
        for (Column hole : waiting) {
            if (columns.get(hole.key) != hole || !hole.missing || hole.borrowed != null) continue;
            if (result.column == null || result.column.isEmpty()) {
                holes.add(hole);
                continue;
            }
            hole.borrowed = result.column.continuedAt(hole.cx, hole.cz);
            show(hole, hole.borrowed);
        }
    }

    private void retryMissing() {
        for (int i = 0; i < MAX_RETRY_CHECKS_PER_FRAME && !missingQueue.isEmpty(); i++) {
            if (store.outstanding() >= MAX_OUTSTANDING_REQUESTS) return;
            Column column = missingQueue.poll();
            if (columns.get(column.key) != column || !column.missing) continue;
            if (column.retryFrame > frame) {
                missingQueue.add(column);
                continue;
            }
            if (!column.requested) request(column);
        }
    }

    private void drainLoadSamples() {
        if (!store.isOpen()) return;
        for (int i = 0; i < MAX_LOAD_SAMPLES_PER_FRAME && !loadSamples.isEmpty(); i++) {
            long key = loadSamples.poll();
            sample((int) (key >> 32), (int) key);
        }
    }

    private void sample(int cx, int cz) {
        HorizonColumn sampled;
        try {
            sampled = source.sampleLoaded(cx, cz, store.states(), store.biomes());
        } catch (RuntimeException failure) {
            reporter.error("Extended horizon could not sample a loaded column", failure);
            return;
        }
        if (sampled == null) return;
        store.persist(sampled);
        Column column = columns.get(key(cx, cz));
        if (column != null && !sampled.isEmpty()) accept(column, sampled);
    }

    private void submitMeshes(TerrainMaterialSet materials) {
        if (materials == null) return;
        int scan = meshQueue.size();
        while (meshesInFlight.get() < MAX_PENDING_MESHES && !meshQueue.isEmpty() && scan-- > 0) {
            Column column = meshQueue.poll();
            column.meshQueued = false;
            if (columns.get(column.key) != column || column.data == null) continue;
            if (frame - column.queuedFrame < NEIGHBOUR_WAIT_FRAMES && neighbourArriving(column)) {
                // Its seams would be cut against nothing and redone; wait a little.
                column.meshQueued = true;
                meshQueue.add(column);
                continue;
            }
            if (column.meshInFlight) {
                // The running task is superseded; requeue once it lands.
                column.generation++;
            }
            final HorizonColumn data = column.data;
            column.data = null;
            final int[][] edges = neighbourEdges(column);
            column.meshedEdges = edges;
            final MeshTask task = new MeshTask(column, ++column.generation, column.wantedDownsample,
                    column.wantedDetail);
            final HorizonSource taskSource = source;
            final HorizonPalette states = store.states();
            final HorizonPalette biomes = store.biomes();
            final int epoch = lookEpoch;
            column.meshInFlight = true;
            meshesInFlight.incrementAndGet();
            try {
                executor().execute(() -> {
                    try {
                        task.result = buildMesh(data, edges, task.downsample, task.detail, taskSource,
                                states, biomes, epoch, materials);
                    } catch (Throwable failure) {
                        task.failure = failure;
                    } finally {
                        ready.add(task);
                    }
                });
            } catch (RuntimeException rejected) {
                meshesInFlight.decrementAndGet();
                column.meshInFlight = false;
                return;
            }
        }
    }

    private void installReady() {
        long deadline = System.nanoTime() + INSTALL_BUDGET_NANOS;
        int installed = 0;
        MeshTask task;
        while (installed < MAX_INSTALLS_PER_FRAME && (task = ready.poll()) != null) {
            meshesInFlight.decrementAndGet();
            Column column = task.owner;
            boolean live = columns.get(column.key) == column && task.generation == column.generation;
            if (columns.get(column.key) == column && task.generation == column.generation) {
                column.meshInFlight = false;
            }
            if (task.failure != null) {
                if (live) reporter.error("Extended horizon mesh failed", task.failure);
                continue;
            }
            if (!live || api == null) {
                disposeResult(task.result);
                continue;
            }
            install(column, task);
            installed++;
            if (System.nanoTime() >= deadline) return;
        }
    }

    private void install(Column column, MeshTask task) {
        List<RemixInstance> created = new ArrayList<>(task.result.pages().length);
        BlockMeshBuilder.MeshPage[] pages = task.result.pages();
        try {
            for (int i = 0; i < pages.length; i++) {
                BlockMeshBuilder.MeshPage page = pages[i];
                if (page == null) continue;
                pages[i] = null;
                RemixMesh mesh = RemixMeshStore.get().create(page.mesh());
                RemixInstance instance = new RemixInstance(mesh)
                        .setTransform(column.pageTransform)
                        .setCategoryFlags(0)
                        .setBlendExt(blendExt(page.category()))
                        .setDoubleSided(true);
                RemixInstanceStore.get().create(instance);
                created.add(instance);
            }
        } catch (RuntimeException failure) {
            reporter.error("Extended horizon install failed", failure);
            for (RemixInstance instance : created) loaded.retire(instance);
            disposeResult(task.result);
            return;
        }
        retirePages(column);
        column.pages.addAll(created);
        column.meshedDownsample = task.downsample;
        column.meshedDetail = task.detail;
        column.pagesVisible = false;
        applyVisibility(column);
        if (column.wantedDetail != task.detail && !column.requested && column.data == null
                && store != null) {
            // The camera or the fade moved while it was meshed; mesh it again.
            if (column.borrowed != null) {
                column.data = column.borrowed;
                queueMesh(column);
            } else {
                request(column);
            }
        }
    }

    private static InstanceInfoBlendEXT blendExt(int category) {
        return ColumnPublicationOrchestrator.blendExtForCategory(category);
    }

    private void applyVisibility(Column column) {
        boolean visible = !column.loadedShowing && !column.pages.isEmpty();
        if (visible == column.pagesVisible) return;
        column.pagesVisible = visible;
        shownColumns += visible ? 1 : -1;
        if (api == null || allHidden) return;
        for (RemixInstance instance : column.pages) {
            if (instance.isDeletedFast()) continue;
            if (visible) {
                submitPage(column, instance);
            } else {
                instance.hideFromScene(api);
            }
        }
    }

    /**
     * Submits a horizon page relative to the current render origin. A hidden page is out of the
     * scene, so the runtime does not move it with the origin: it is placed again at every submit.
     */
    private void submitPage(Column column, RemixInstance instance) {
        ColumnPublicationOrchestrator.placeColumn(
                column.pageTransform, renderOrigin, column.cx, column.cz);
        instance.setTransform(column.pageTransform);
        instance.drawFast(api);
    }

    private void retirePages(Column column) {
        if (column.pagesVisible) {
            column.pagesVisible = false;
            shownColumns--;
        }
        for (RemixInstance instance : column.pages) loaded.retire(instance);
        column.pages.clear();
    }

    /** Whether a neighbour the column's seams depend on has its data on the way. */
    private boolean neighbourArriving(Column column) {
        for (int side = 0; side < 4; side++) {
            Column neighbour = columns.get(key(column.cx + SIDE_DX[side], column.cz + SIDE_DZ[side]));
            if (neighbour != null && neighbour.requested && neighbour.heights == null) return true;
        }
        return false;
    }

    /**
     * Neighbour heights as {@link LodColumnBuilder} takes them: tops north,
     * south, west, east, then solid ground in the same order. A loaded far
     * mesh's heights win; else the neighbour's horizon data, shown or not, which
     * also stands in for a loaded column drawn in full detail; else a deep
     * skirt beside full detail, or, where nothing is there, a skirt down to the
     * column's own lowest ground.
     */
    private int[][] neighbourEdges(Column column) {
        int[][] edges = new int[8][];
        for (int side = 0; side < 4; side++) {
            int ncx = column.cx + SIDE_DX[side];
            int ncz = column.cz + SIDE_DZ[side];
            int[] heights = null;
            int[] solid = null;
            boolean loadedShows = loaded.isColumnShowing(ncx, ncz);
            if (loadedShows) {
                heights = loaded.lodHeightsOf(ncx, ncz);
                solid = heights == null ? null : loaded.lodSolidHeightsOf(ncx, ncz);
            }
            if (heights == null) {
                Column neighbour = columns.get(key(ncx, ncz));
                if (neighbour != null) {
                    heights = neighbour.heights;
                    solid = neighbour.solid;
                }
            }
            if (heights == null) {
                // Full detail with nothing known of its heights: a deep skirt, which
                // its own surface hides; nothing there: down to this column's ground.
                int[] unknown = loadedShows ? null : LodColumnBuilder.ABSENT_EDGE;
                edges[side] = unknown;
                edges[4 + side] = unknown;
                continue;
            }
            edges[side] = edge(heights, side);
            edges[4 + side] = solid == null ? null : edge(solid, side);
        }
        return edges;
    }

    /** The neighbour's cells that touch this column on {@code side}. */
    static int[] edge(int[] neighbourHeights, int side) {
        int[] out = new int[16];
        for (int i = 0; i < 16; i++) {
            switch (side) {
                case 0 -> out[i] = neighbourHeights[15 * 16 + i]; // north neighbour's z = 15 row
                case 1 -> out[i] = neighbourHeights[i];           // south neighbour's z = 0 row
                case 2 -> out[i] = neighbourHeights[i * 16 + 15]; // west neighbour's x = 15 column
                default -> out[i] = neighbourHeights[i * 16];     // east neighbour's x = 0 column
            }
        }
        return out;
    }

    // --- mesh thread ---

    private final ThreadLocal<Map<Long, HorizonLook>> looks = ThreadLocal.withInitial(HashMap::new);
    private final ThreadLocal<int[]> looksEpoch = ThreadLocal.withInitial(() -> new int[] {-1});

    private LodColumnBuilder.Result buildMesh(HorizonColumn data, int[][] edges, int downsample,
                                              int detail, HorizonSource lookSource, HorizonPalette states,
                                              HorizonPalette biomes, int epoch,
                                              TerrainMaterialSet materials) {
        Map<Long, HorizonLook> cache = looks.get();
        int[] seen = looksEpoch.get();
        if (seen[0] != epoch) {
            cache.clear();
            seen[0] = epoch;
        }
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        fillLayers(data, new Looks() {
            @Override
            public HorizonLook look(int stateId, int biomeId) {
                return cache.computeIfAbsent(lookKey(stateId, biomeId, false),
                        k -> lookSource.look(states.name(stateId), biomes.name(biomeId)));
            }

            @Override
            public HorizonLook sideLook(int stateId, int biomeId) {
                return cache.computeIfAbsent(lookKey(stateId, biomeId, true),
                        k -> lookSource.sideLook(states.name(stateId), biomes.name(biomeId)));
            }
        }, layers);
        return builder.buildFromLayers(data.cx, data.cz, layers, edges, downsample, detail,
                materials::materialForBucket);
    }

    private static long lookKey(int stateId, int biomeId, boolean side) {
        return ((long) stateId << 32) | (biomeId & 0xFFFFFFFFL) | (side ? 1L << 62 : 0L);
    }

    /** Resolves how a palette state looks in a palette biome. */
    interface Looks {
        HorizonLook look(int stateId, int biomeId);

        /** The state's side face; by default its top look. */
        default HorizonLook sideLook(int stateId, int biomeId) {
            return look(stateId, biomeId);
        }
    }

    /**
     * Fills far-mesh layers from horizon data: the ground top of every cell, its
     * skirts in the top block's side look over the block beneath it, the bed
     * under translucent tops, and the canopy above the ground.
     */
    static void fillLayers(HorizonColumn data, Looks looks, LodColumnBuilder.Layers layers) {
        for (int cell = 0; cell < HorizonColumn.CELLS; cell++) {
            short height = data.topHeight[cell];
            if (height == HorizonColumn.NO_SURFACE) continue;
            HorizonLook look = looks.look(data.topState[cell], data.biome[cell]);
            if (look == null) continue;
            set(layers.top, cell, height, look);
            short bed = data.floorHeight[cell];
            if (look.category() == TerrainCategory.TRANSLUCENT) {
                if (bed != HorizonColumn.NO_SURFACE && bed < height) {
                    HorizonLook bedLook = looks.look(data.floorState[cell], data.biome[cell]);
                    if (bedLook != null && bedLook.category() != TerrainCategory.TRANSLUCENT) {
                        set(layers.floor, cell, bed, bedLook);
                    }
                }
            } else {
                HorizonLook side = looks.sideLook(data.topState[cell], data.biome[cell]);
                if (side != null) set(layers.side, cell, height, side);
                short under = data.subState[cell];
                if (under != HorizonColumn.NO_STATE) {
                    HorizonLook subLook = looks.sideLook(under, data.biome[cell]);
                    if (subLook != null) set(layers.subsurface, cell, height - 1, subLook);
                }
            }
            short canopy = data.canopyHeight[cell];
            if (canopy != HorizonColumn.NO_SURFACE && canopy > height) {
                HorizonLook canopyLook = looks.look(data.canopyState[cell], data.biome[cell]);
                if (canopyLook != null) {
                    set(layers.canopy, cell, canopy, canopyLook);
                    short bottom = data.canopyBottom[cell];
                    layers.canopyBottom[cell] = bottom == HorizonColumn.NO_SURFACE
                            ? FarSurfaceInput.NO_SURFACE : bottom;
                }
            }
        }
    }

    private static void set(LodColumnBuilder.Layer layer, int cell, int height, HorizonLook look) {
        layer.set(cell, height, look.bucket(), look.category(), look.color(),
                look.boundsMin(), look.boundsMax(), look.u0(), look.v0(), look.du(), look.dv());
    }

    private ExecutorService executor() {
        if (meshExecutor == null) {
            meshExecutor = Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "RTX Remix horizon mesher");
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                return thread;
            });
        }
        return meshExecutor;
    }

    private static void disposeResult(LodColumnBuilder.Result result) {
        if (result == null) return;
        for (BlockMeshBuilder.MeshPage page : result.pages()) {
            if (page != null) page.mesh().disposeData();
        }
    }

    /** Chunk keys, packed as everywhere else in terrain. */
    private static long key(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }
}
