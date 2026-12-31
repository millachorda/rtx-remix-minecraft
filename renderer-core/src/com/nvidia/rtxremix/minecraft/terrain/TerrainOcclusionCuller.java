/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.minecraft.util.LongHashSet;
import com.nvidia.rtxremix.minecraft.util.LongIntMap;
import com.nvidia.rtxremix.minecraft.util.LongObjectMap;

import java.util.Arrays;

/**
 * Decides which vertical bands of terrain are enclosed: neither reachable from
 * the camera's section through open section faces nor open to the sky. Their
 * pages leave the Remix scene, so sealed caves and underground volumes stop
 * costing BVH build and traversal; anything connected to the camera's space,
 * through a cave mouth for example, stays and keeps lighting through openings.
 *
 * <p>Reachability is a section flood from the camera section. A section is
 * entered through a face and left through the faces its own interior connects
 * to that one ({@link SectionFaceConnectivity}, vanilla's per-section visibility
 * relation), and two sections connect only where their facing openness masks
 * overlap. A section without captured data is open only when the world says it
 * is air ({@link SectionAirQuery}): the stone around enclosed caves may not be
 * captured yet (vanilla compiles only sections its own visibility walk reaches,
 * and {@link OffscreenSectionSweep} fills in only the camera's surroundings and
 * the surface band of the full-detail volume, over several frames), and treating
 * it as air let the flood run through the whole underground. An uncaptured
 * section that holds blocks is closed to the flood and to the sky until its
 * capture arrives, which for a buried section may be never. The flood is
 * rebuilt into a second set in per-frame slices and swapped in when complete,
 * like the light flood in {@link TerrainState}; it has its own radius and no
 * vertical bound, so its result never changes which lights are drawn.
 *
 * <p>Hysteresis: culling is the slow direction. A sweep re-evaluates the
 * columns around the camera a few columns per frame, and a band is culled only
 * when two consecutive sweeps found it eligible, from a flood that started
 * after the band was last revealed. Revealing is immediate: a camera section
 * change unculls the bands around the camera and floods through every culled
 * band connected to it, and a section capture that touches visible space does
 * the same from that section, so walking or digging into a cave never shows
 * missing geometry. Render thread only.
 */
public final class TerrainOcclusionCuller {

    /** Kill switch: {@code -Drtxremix.terrainOcclusionCull=false} disables banding and culling. */
    public static final boolean AVAILABLE =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.terrainOcclusionCull"));
    /** Sections per culling band, and so per terrain page, while the cull is available. */
    public static final int BAND_SECTIONS = Math.max(1, Math.min(8,
            Integer.getInteger("rtxremix.terrainOcclusion.bandSections", 2)));
    /** Sections around the camera, on every axis, that are never culled. */
    static final int GUARD_SECTIONS = Math.max(0,
            Integer.getInteger("rtxremix.terrainOcclusion.guardSections", 1));
    /** Chunks the flood reaches past the cull radius, so paths that leave the radius still count. */
    static final int FLOOD_MARGIN_CHUNKS = 2;
    /** How far, in sections, the camera may be from the published flood's seed before it is stale. */
    static final int SEED_TOLERANCE_SECTIONS = 4;
    private static final long DEFAULT_FLOOD_SLICE_NANOS = Math.max(50_000L,
            Long.getLong("rtxremix.terrainOcclusion.floodSliceNs", 500_000L));
    private static final long DEFAULT_COOLDOWN_NANOS = 200_000_000L;
    private static final long SWEEP_BUDGET_NANOS = 300_000L;
    private static final int SWEEP_MAX_COLUMNS_PER_FRAME = 64;
    private static final int REVEAL_MAX_SECTIONS = 16_384;
    private static final int FLOOD_DEADLINE_CHECK_INTERVAL = 16;

    private static final int[] FACE_DX = {0, 0, 1, -1, 0, 0};
    private static final int[] FACE_DY = {1, -1, 0, 0, 0, 0};
    private static final int[] FACE_DZ = {0, 0, 0, 0, 1, -1};

    /**
     * Whether a section the terrain holds no capture for is air. A section
     * that holds blocks but was never captured, because vanilla's walk has not
     * reached it, is treated as solid.
     */
    @FunctionalInterface
    public interface SectionAirQuery {
        boolean isAir(int cx, int sy, int cz);
    }

    /** Flood state flag: the section has no capture and holds blocks, so it is closed. */
    private static final int STATE_UNCAPTURED_SOLID = 1 << 16;
    /** Not entered, but its solid boundary closes off a reached opening, so that face is on screen. */
    private static final int STATE_SEEN = 1 << 17;

    /** Cull state of one column: one bit per band, relative to the world's lowest band. */
    static final class ColumnCull {
        final int cx;
        final int cz;
        long culled;
        /** Bands the previous sweep found eligible. */
        long eligible;
        int culledSections;
        long changeStamp;
        /** A band of this column was revealed after the flood with this serial started. */
        long revealSerial = -1L;

        ColumnCull(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }
    }

    private final TerrainState terrain;
    private final long floodSliceNanos;
    private final long cooldownNanos;
    private final long sweepBudgetNanos;
    private final SectionFaceConnectivity connectivity = new SectionFaceConnectivity();
    private SectionAirQuery airQuery = (cx, sy, cz) -> true;

    private boolean enabled = true;
    private int cullRadiusChunks = 12;
    private int bottomSy = -4;
    private int topSy = 20;
    private int baseBand = BlockMeshBuilder.bandOf(-4, BAND_SECTIONS);

    private int playerCx = Integer.MIN_VALUE;
    private int playerCz = Integer.MIN_VALUE;
    private int playerSy = Integer.MIN_VALUE;
    private int playerBx;
    private int playerBy;
    private int playerBz;

    // --- flood ---
    private LongIntMap published = new LongIntMap(4096);
    private LongIntMap building = new LongIntMap(4096);
    private boolean publishedValid;
    private int publishedSeedCx;
    private int publishedSeedCz;
    private int publishedSeedSy;
    private long publishedSerial = -1L;
    private int publishedReached;
    private int buildReached;
    private boolean buildInFlight;
    private boolean buildValid;
    private int buildSeedCx;
    private int buildSeedCz;
    private int buildSeedSy;
    private int buildRadius;
    private long buildSerial;
    private long serialCounter;
    private boolean floodDirty = true;
    private long lastBuildStartNanos;
    /** Four ints per entry: cx, cz, sy, entry face (-1 for the seed). */
    private int[] queue = new int[4 * 4096];
    private int head;
    private int tail;

    // --- cull state ---
    private final LongObjectMap<ColumnCull> columns = new LongObjectMap<>();
    private int culledSections;

    // --- sweep ---
    private int sweepIndex;
    private int sweepTotal;
    private int sweepSide;
    private int sweepRadius;
    private int sweepCx;
    private int sweepCz;
    private final long[] skyOpen = new long[4];

    // --- changed columns for the publisher ---
    private long[] changed = new long[64];
    private int changedCount;
    private long changeStamp = 1L;

    // --- reveal ---
    private int[] revealQueue = new int[3 * 1024];
    private final LongHashSet revealSeen = new LongHashSet(1024);

    public TerrainOcclusionCuller(TerrainState terrain) {
        this(terrain, DEFAULT_FLOOD_SLICE_NANOS, DEFAULT_COOLDOWN_NANOS, SWEEP_BUDGET_NANOS);
    }

    TerrainOcclusionCuller(TerrainState terrain, long floodSliceNanos, long cooldownNanos,
                           long sweepBudgetNanos) {
        this.terrain = terrain;
        this.floodSliceNanos = floodSliceNanos;
        this.cooldownNanos = cooldownNanos;
        this.sweepBudgetNanos = sweepBudgetNanos;
    }

    // --- configuration ---

    /** Sets how uncaptured sections are classified; the default treats them all as air. */
    public void setAirQuery(SectionAirQuery query) {
        this.airQuery = query == null ? (cx, sy, cz) -> true : query;
        floodDirty = true;
    }

    /**
     * Applies the frame's settings. A disabled cull reveals everything at once;
     * a changed radius or world height dirties the flood.
     *
     * @param cullRadiusChunks Chebyshev radius, in chunks, inside which bands may be culled
     * @param bottomSectionY   lowest section of the world
     * @param topSectionY      one past the highest section of the world
     */
    public void configure(boolean enabled, int cullRadiusChunks,
                          int bottomSectionY, int topSectionY) {
        int radius = Math.max(0, cullRadiusChunks);
        if (bottomSectionY != bottomSy || topSectionY != topSy) {
            uncullAll();
            bottomSy = bottomSectionY;
            topSy = Math.max(bottomSectionY + 1, topSectionY);
            baseBand = BlockMeshBuilder.bandOf(bottomSy, BAND_SECTIONS);
            floodDirty = true;
        }
        if (radius != cullRadiusChunks()) {
            this.cullRadiusChunks = radius;
            floodDirty = true;
        }
        if (enabled != this.enabled) {
            this.enabled = enabled;
            if (!enabled) uncullAll();
            floodDirty = true;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    int cullRadiusChunks() {
        return cullRadiusChunks;
    }

    /** The camera's block position. A new section reveals the bands around it at once. */
    public void setPlayer(int blockX, int blockY, int blockZ) {
        playerBx = blockX;
        playerBy = blockY;
        playerBz = blockZ;
        int cx = blockX >> 4;
        int cz = blockZ >> 4;
        int sy = blockY >> 4;
        if (cx == playerCx && cz == playerCz && sy == playerSy) return;
        playerCx = cx;
        playerCz = cz;
        playerSy = sy;
        floodDirty = true;
        if (enabled && culledSections > 0) revealAroundPlayer();
    }

    // --- terrain events ---

    /** A section was added or its capture replaced. */
    public void onSectionChanged(int cx, int sy, int cz) {
        floodDirty = true;
        touchColumn(cx, sy, cz);
        if (enabled && culledSections > 0) revealFromChange(cx, sy, cz);
    }

    /** A section left the terrain, which makes it open air. */
    public void onSectionRemoved(int cx, int sy, int cz) {
        onSectionChanged(cx, sy, cz);
    }

    /** A column left the terrain; its pages are retired, so nothing needs revealing. */
    public void onColumnRemoved(int cx, int cz) {
        floodDirty = true;
        ColumnCull removed = columns.remove(TerrainState.packKey(cx, cz));
        if (removed != null) culledSections -= removed.culledSections;
    }

    // --- per-frame work ---

    /** Advances the flood by one slice and the sweep by a bounded number of columns. */
    public void update(long nowNanos) {
        if (!enabled) return;
        advanceFlood(nowNanos);
        advanceSweep(System.nanoTime() + sweepBudgetNanos);
    }

    // --- queries ---

    /** Whether the band holding {@code band} of this column is out of the scene. */
    public boolean isBandCulled(int cx, int cz, int band) {
        if (!enabled || culledSections == 0 || band == BlockMeshBuilder.NO_BAND) return false;
        ColumnCull column = columns.get(TerrainState.packKey(cx, cz));
        if (column == null || column.culled == 0) return false;
        int bit = band - baseBand;
        return bit >= 0 && bit < 64 && (column.culled & (1L << bit)) != 0;
    }

    public boolean isSectionCulled(int cx, int sy, int cz) {
        return isBandCulled(cx, cz, BlockMeshBuilder.bandOf(sy, BAND_SECTIONS));
    }

    /** Sections whose band is currently culled. */
    public int culledSectionCount() {
        return culledSections;
    }

    /** Sections in the published reachable set. */
    public int reachableSectionCount() {
        return publishedReached;
    }

    public boolean isFloodBuildInFlight() {
        return buildInFlight;
    }

    /** Columns whose culled bands changed since {@link #clearChanges()}. */
    public int changedColumnCount() {
        return changedCount;
    }

    public long changedColumnKey(int index) {
        return changed[index];
    }

    public void clearChanges() {
        changedCount = 0;
        changeStamp++;
    }

    public void clear() {
        published.clear();
        building.clear();
        publishedReached = 0;
        buildReached = 0;
        publishedValid = false;
        publishedSerial = -1L;
        buildInFlight = false;
        floodDirty = true;
        head = tail = 0;
        columns.clear();
        culledSections = 0;
        sweepIndex = 0;
        sweepTotal = 0;
        changedCount = 0;
        changeStamp++;
        playerCx = playerCz = playerSy = Integer.MIN_VALUE;
    }

    // --- flood ---

    private void advanceFlood(long now) {
        if (!buildInFlight) {
            if (!floodDirty) return;
            if (publishedValid && now - lastBuildStartNanos < cooldownNanos) return;
            startBuild(now);
        }
        continueBuild(System.nanoTime() + floodSliceNanos);
    }

    private void startBuild(long now) {
        floodDirty = false;
        lastBuildStartNanos = now;
        building.clear();
        buildReached = 0;
        head = tail = 0;
        buildSerial = ++serialCounter;
        buildInFlight = true;
        buildRadius = cullRadiusChunks + FLOOD_MARGIN_CHUNKS;
        buildSeedCx = playerCx;
        buildSeedCz = playerCz;
        buildSeedSy = playerSy;
        buildValid = seedIsValid();
        if (buildValid) enqueue(playerCx, playerCz, playerSy, -1);
    }

    /**
     * A flood needs the camera's column, a section inside the world, and a camera
     * outside opaque blocks; like vanilla, a camera inside a block culls nothing.
     */
    private boolean seedIsValid() {
        if (playerSy == Integer.MIN_VALUE || playerSy < bottomSy || playerSy >= topSy) return false;
        TerrainState.ChunkColumn column = terrain.findColumn(playerCx, playerCz);
        if (column == null || column.isEmpty()) return false;
        TerrainState.SectionEntry section = column.section(playerSy);
        if (section == null || section.opacityBitmap == null) return true;
        int cell = ((playerBy & 15) << 8) | ((playerBz & 15) << 4) | (playerBx & 15);
        return (section.opacityBitmap[cell >> 6] & (1L << (cell & 63))) == 0;
    }

    private void continueBuild(long deadline) {
        int processed = 0;
        while (head < tail) {
            if ((++processed % FLOOD_DEADLINE_CHECK_INTERVAL) == 0 && System.nanoTime() >= deadline) {
                return;
            }
            int q = head++ * 4;
            visit(queue[q], queue[q + 1], queue[q + 2], queue[q + 3]);
        }
        publishBuild();
    }

    private void visit(int cx, int cz, int sy, int entryFace) {
        long key = pack3D(cx, cz, sy);
        int state = building.getOrDefault(key, 0);
        int entered = entryFace < 0 ? SectionFaceConnectivity.ALL_FACES : 1 << entryFace;
        int newEntered = entered & ~state & SectionFaceConnectivity.ALL_FACES;
        if (newEntered == 0) return;
        if ((state & STATE_UNCAPTURED_SOLID) != 0) return;

        TerrainState.ChunkColumn column = terrain.findColumn(cx, cz);
        if (column == null) return;
        TerrainState.SectionEntry section = column.section(sy);
        if (section == null && entryFace >= 0 && !airQuery.isAir(cx, sy, cz)) {
            // Blocks nobody captured yet: closed, and remembered so the world
            // is asked once per flood.
            building.put(key, STATE_UNCAPTURED_SOLID);
            return;
        }
        if ((state & SectionFaceConnectivity.ALL_FACES) == 0) buildReached++;
        int exits;
        if (entryFace < 0) {
            exits = SectionFaceConnectivity.ALL_FACES;
        } else {
            long relation = connectivityOf(section);
            exits = 0;
            for (int face = 0; face < 6; face++) {
                if ((newEntered & (1 << face)) != 0) {
                    exits |= SectionFaceConnectivity.exits(relation, face);
                }
            }
        }
        int newExits = exits & ~(state >>> 8) & SectionFaceConnectivity.ALL_FACES;
        building.put(key, state | newEntered | (newExits << 8));

        for (int face = 0; face < 6; face++) {
            if ((newExits & (1 << face)) == 0) continue;
            int ncx = cx + FACE_DX[face];
            int ncz = cz + FACE_DZ[face];
            int nsy = sy + FACE_DY[face];
            if (nsy < bottomSy || nsy >= topSy) continue;
            if (Math.abs(ncx - buildSeedCx) > buildRadius
                    || Math.abs(ncz - buildSeedCz) > buildRadius) {
                continue;
            }
            TerrainState.ChunkColumn neighbourColumn = face < 2 ? column : terrain.findColumn(ncx, ncz);
            if (neighbourColumn == null) continue;
            TerrainState.SectionEntry neighbour = neighbourColumn.section(nsy);
            if (!boundaryOpen(section, neighbour, face)) {
                if (neighbour != null && faceMask(section, face) != 0) {
                    long nKey = pack3D(ncx, ncz, nsy);
                    building.put(nKey, building.getOrDefault(nKey, 0) | STATE_SEEN);
                }
                continue;
            }
            enqueue(ncx, ncz, nsy, SectionFaceConnectivity.opposite(face));
        }
    }

    private void enqueue(int cx, int cz, int sy, int entryFace) {
        int i = tail * 4;
        if (i + 4 > queue.length) {
            if (head > 0) {
                System.arraycopy(queue, head * 4, queue, 0, (tail - head) * 4);
                tail -= head;
                head = 0;
                i = tail * 4;
            }
            if (i + 4 > queue.length) queue = Arrays.copyOf(queue, queue.length * 2);
        }
        queue[i] = cx;
        queue[i + 1] = cz;
        queue[i + 2] = sy;
        queue[i + 3] = entryFace;
        tail++;
    }

    private void publishBuild() {
        LongIntMap finished = building;
        building = published;
        published = finished;
        publishedValid = buildValid;
        publishedReached = buildReached;
        publishedSeedCx = buildSeedCx;
        publishedSeedCz = buildSeedCz;
        publishedSeedSy = buildSeedSy;
        publishedSerial = buildSerial;
        buildInFlight = false;
        head = tail = 0;
    }

    private long connectivityOf(TerrainState.SectionEntry section) {
        if (section == null) return SectionFaceConnectivity.ALL;
        long relation = section.faceConnectivity;
        if (relation == -1L) {
            relation = connectivity.compute(section.opacityBitmap);
            section.faceConnectivity = relation;
        }
        return relation;
    }

    /** Whether the published flood describes the camera's current neighbourhood. */
    private boolean floodReliable() {
        return publishedValid
                && Math.abs(publishedSeedCx - playerCx) <= SEED_TOLERANCE_SECTIONS
                && Math.abs(publishedSeedCz - playerCz) <= SEED_TOLERANCE_SECTIONS
                && Math.abs(publishedSeedSy - playerSy) <= SEED_TOLERANCE_SECTIONS;
    }

    // --- sweep ---

    private void advanceSweep(long deadline) {
        if (playerCx == Integer.MIN_VALUE) return;
        if (sweepIndex >= sweepTotal) {
            sweepRadius = cullRadiusChunks + FLOOD_MARGIN_CHUNKS;
            sweepSide = sweepRadius * 2 + 1;
            sweepTotal = sweepSide * sweepSide;
            sweepIndex = 0;
            sweepCx = playerCx;
            sweepCz = playerCz;
        }
        int processed = 0;
        while (sweepIndex < sweepTotal && processed < SWEEP_MAX_COLUMNS_PER_FRAME) {
            if (processed > 0 && (processed & 7) == 0 && System.nanoTime() >= deadline) return;
            int index = sweepIndex++;
            int cx = sweepCx + index % sweepSide - sweepRadius;
            int cz = sweepCz + index / sweepSide - sweepRadius;
            evaluateColumn(cx, cz);
            processed++;
        }
    }

    /** Evaluates one column now; exposed for tests that do not want to drive the sweep. */
    void evaluateColumn(int cx, int cz) {
        long key = TerrainState.packKey(cx, cz);
        TerrainState.ChunkColumn column = terrain.findColumn(cx, cz);
        ColumnCull cull = columns.get(key);
        if (column == null) {
            if (cull != null) {
                columns.remove(key);
                culledSections -= cull.culledSections;
            }
            return;
        }
        long eligibleNow = 0L;
        int distance = Math.max(Math.abs(cx - playerCx), Math.abs(cz - playerCz));
        if (enabled && distance <= cullRadiusChunks && floodReliable()
                && (cull == null || publishedSerial > cull.revealSerial)) {
            eligibleNow = eligibleBands(column);
        }
        if (cull == null) {
            if (eligibleNow == 0L) return;
            cull = new ColumnCull(cx, cz);
            columns.put(key, cull);
        }
        long culledNow = (cull.culled | cull.eligible) & eligibleNow;
        cull.eligible = eligibleNow;
        if (culledNow != cull.culled) {
            cull.culled = culledNow;
            recount(cull, column);
            markChanged(cull);
        }
    }

    /**
     * Bands of the column whose every captured section is unreachable, below the
     * column's sky-visible surface, and outside the camera guard.
     */
    private long eligibleBands(TerrainState.ChunkColumn column) {
        Arrays.fill(skyOpen, -1L);
        long present = 0L;
        long blocked = 0L;
        for (int sy = topSy - 1; sy >= bottomSy; sy--) {
            TerrainState.SectionEntry section = column.section(sy);
            boolean air = section != null || airQuery.isAir(column.cx, sy, column.cz);
            boolean exposed = advanceSky(section, air);
            int bit = BlockMeshBuilder.bandOf(sy, BAND_SECTIONS) - baseBand;
            if (bit < 0 || bit >= 64) continue;
            long mask = 1L << bit;
            if (section == null) {
                // No capture: it holds nothing to cull, but a band that shares
                // it with visible space must stay, or a block placed there, or
                // its capture arriving, would land in a hidden band.
                if (exposed || reached(column.cx, column.cz, sy)) {
                    blocked |= mask;
                }
                continue;
            }
            present |= mask;
            if (exposed
                    || inGuard(column.cx, column.cz, sy)
                    || onScreen(column.cx, column.cz, sy)) {
                blocked |= mask;
            }
        }
        return present & ~blocked;
    }

    /**
     * Steps the column's open-to-sky cells down through one section. Returns
     * whether any sky reaches the section's top boundary: a top layer without an
     * opening is itself what the sky, and the camera, sees. A missing air
     * section passes the sky through unchanged; a missing section that holds
     * blocks stops it, since nothing is known about its cells.
     */
    private boolean advanceSky(TerrainState.SectionEntry section, boolean air) {
        long[] open = skyOpen;
        boolean exposed = (open[0] | open[1] | open[2] | open[3]) != 0;
        if (section == null || section.opacityBitmap == null) {
            if (section == null && !air) Arrays.fill(open, 0L);
            return exposed;
        }
        long[] opacity = section.opacityBitmap;
        for (int y = 15; y >= 0; y--) {
            int base = y * 4;
            open[0] &= ~opacity[base];
            open[1] &= ~opacity[base + 1];
            open[2] &= ~opacity[base + 2];
            open[3] &= ~opacity[base + 3];
        }
        return exposed;
    }

    private boolean inGuard(int cx, int cz, int sy) {
        return Math.abs(cx - playerCx) <= GUARD_SECTIONS
                && Math.abs(cz - playerCz) <= GUARD_SECTIONS
                && Math.abs(sy - playerSy) <= GUARD_SECTIONS;
    }

    private void recount(ColumnCull cull, TerrainState.ChunkColumn column) {
        int count = 0;
        if (cull.culled != 0 && column != null) {
            java.util.List<TerrainState.SectionEntry> entries = column.sectionEntries();
            for (int i = 0, n = entries.size(); i < n; i++) {
                int bit = BlockMeshBuilder.bandOf(entries.get(i).sy, BAND_SECTIONS) - baseBand;
                if (bit >= 0 && bit < 64 && (cull.culled & (1L << bit)) != 0) count++;
            }
        }
        culledSections += count - cull.culledSections;
        cull.culledSections = count;
    }

    private void markChanged(ColumnCull cull) {
        if (cull.changeStamp == changeStamp) return;
        cull.changeStamp = changeStamp;
        if (changedCount == changed.length) changed = Arrays.copyOf(changed, changed.length * 2);
        changed[changedCount++] = TerrainState.packKey(cull.cx, cull.cz);
    }

    private void uncullAll() {
        if (culledSections == 0 && columns.isEmpty()) return;
        for (ColumnCull cull : columns.values()) {
            cull.eligible = 0L;
            if (cull.culled != 0L) {
                cull.culled = 0L;
                markChanged(cull);
            }
            cull.culledSections = 0;
        }
        culledSections = 0;
    }

    // --- reveal ---

    /** Forgets eligibility of the changed band so a flood that predates the change cannot cull it. */
    private void touchColumn(int cx, int sy, int cz) {
        ColumnCull cull = columns.get(TerrainState.packKey(cx, cz));
        if (cull == null) return;
        int bit = BlockMeshBuilder.bandOf(sy, BAND_SECTIONS) - baseBand;
        if (bit >= 0 && bit < 64) cull.eligible &= ~(1L << bit);
        cull.revealSerial = serialCounter;
        // A section that joined or left a culled band changes its section count.
        if (cull.culled != 0L) recount(cull, terrain.findColumn(cx, cz));
    }

    /**
     * Reveals the camera's own band and everything culled connected to it, which
     * covers a teleport into an enclosed volume, then the guard around it.
     */
    private void revealAroundPlayer() {
        uncullBand(playerCx, playerSy, playerCz);
        revealFlood(playerCx, playerSy, playerCz, false);
        for (int dx = -GUARD_SECTIONS; dx <= GUARD_SECTIONS; dx++) {
            for (int dz = -GUARD_SECTIONS; dz <= GUARD_SECTIONS; dz++) {
                for (int dy = -GUARD_SECTIONS; dy <= GUARD_SECTIONS; dy++) {
                    uncullBand(playerCx + dx, playerSy + dy, playerCz + dz);
                }
            }
        }
    }

    /**
     * A capture in visible space floods into the culled bands it opens onto. A
     * capture inside a culled band reveals only when it now opens onto visible,
     * reachable space, so activity sealed inside a cave does not churn it.
     */
    private void revealFromChange(int cx, int sy, int cz) {
        if (isSectionCulled(cx, sy, cz)) {
            if (!opensOntoVisibleSpace(cx, sy, cz)) return;
            uncullBand(cx, sy, cz);
        }
        revealFlood(cx, sy, cz, true);
    }

    private boolean opensOntoVisibleSpace(int cx, int sy, int cz) {
        TerrainState.SectionEntry section = terrain.findSection(cx, sy, cz);
        for (int face = 0; face < 6; face++) {
            int ncx = cx + FACE_DX[face];
            int ncz = cz + FACE_DZ[face];
            int nsy = sy + FACE_DY[face];
            if (nsy < bottomSy || nsy >= topSy) continue;
            if (terrain.findColumn(ncx, ncz) == null) continue;
            if (isSectionCulled(ncx, nsy, ncz)) continue;
            if (!inGuard(ncx, ncz, nsy) && !reached(ncx, ncz, nsy)) continue;
            if (boundaryOpen(section, terrain.findSection(ncx, nsy, ncz), face)) return true;
        }
        return false;
    }

    /**
     * Floods from a visible section through open boundaries into culled bands,
     * revealing each. Only culled or just-revealed sections are traversed, so
     * the cost is bounded by the enclosed volume being opened.
     */
    private void revealFlood(int startCx, int startSy, int startCz, boolean precheck) {
        // The flood starts from the whole visible band, because a band's other
        // sections stop looking culled the moment it is revealed.
        int bandBottomSy = BlockMeshBuilder.bandOf(startSy, BAND_SECTIONS) * BAND_SECTIONS;
        if (precheck) {
            boolean any = false;
            for (int sy = bandBottomSy; sy < bandBottomSy + BAND_SECTIONS && !any; sy++) {
                any = hasCulledNeighbour(startCx, sy, startCz);
            }
            if (!any) return;
        }
        revealSeen.clear();
        int qHead = 0;
        int qTail = 0;
        for (int sy = bandBottomSy; sy < bandBottomSy + BAND_SECTIONS; sy++) {
            if (sy < bottomSy || sy >= topSy) continue;
            revealSeen.add(pack3D(startCx, startCz, sy));
            qTail = revealPush(qTail, startCx, sy, startCz);
        }
        int visited = 0;
        while (qHead < qTail && visited < REVEAL_MAX_SECTIONS) {
            int q = qHead++ * 3;
            int cx = revealQueue[q];
            int sy = revealQueue[q + 1];
            int cz = revealQueue[q + 2];
            visited++;
            TerrainState.SectionEntry section = terrain.findSection(cx, sy, cz);
            for (int face = 0; face < 6; face++) {
                int ncx = cx + FACE_DX[face];
                int ncz = cz + FACE_DZ[face];
                int nsy = sy + FACE_DY[face];
                if (nsy < bottomSy || nsy >= topSy) continue;
                long nKey = pack3D(ncx, ncz, nsy);
                if (revealSeen.contains(nKey)) continue;
                if (!isSectionCulled(ncx, nsy, ncz)) continue;
                if (!boundaryOpen(section, terrain.findSection(ncx, nsy, ncz), face)) {
                    // A solid wall of revealed space shows, but leads nowhere.
                    if (faceMask(section, face) != 0) uncullBand(ncx, nsy, ncz);
                    continue;
                }
                // Reveal the whole band and keep flooding from all of its sections:
                // once unculled they no longer look culled to this loop.
                uncullBand(ncx, nsy, ncz);
                int bandBottom = BlockMeshBuilder.bandOf(nsy, BAND_SECTIONS) * BAND_SECTIONS;
                for (int bsy = bandBottom; bsy < bandBottom + BAND_SECTIONS; bsy++) {
                    if (bsy < bottomSy || bsy >= topSy) continue;
                    if (revealSeen.add(pack3D(ncx, ncz, bsy))) {
                        qTail = revealPush(qTail, ncx, bsy, ncz);
                    }
                }
            }
            // Compact the queue when it fills, so long reveals do not grow it unboundedly.
            if (qTail * 3 + 3 * 6 * BAND_SECTIONS > revealQueue.length && qHead > 0) {
                System.arraycopy(revealQueue, qHead * 3, revealQueue, 0, (qTail - qHead) * 3);
                qTail -= qHead;
                qHead = 0;
            }
        }
    }

    private boolean hasCulledNeighbour(int cx, int sy, int cz) {
        for (int face = 0; face < 6; face++) {
            int nsy = sy + FACE_DY[face];
            if (nsy < bottomSy || nsy >= topSy) continue;
            if (isSectionCulled(cx + FACE_DX[face], nsy, cz + FACE_DZ[face])) return true;
        }
        return false;
    }

    private int revealPush(int qTail, int cx, int sy, int cz) {
        int i = qTail * 3;
        if (i + 3 > revealQueue.length) revealQueue = Arrays.copyOf(revealQueue, revealQueue.length * 2);
        revealQueue[i] = cx;
        revealQueue[i + 1] = sy;
        revealQueue[i + 2] = cz;
        return qTail + 1;
    }

    private void uncullBand(int cx, int sy, int cz) {
        ColumnCull cull = columns.get(TerrainState.packKey(cx, cz));
        if (cull == null) return;
        int bit = BlockMeshBuilder.bandOf(sy, BAND_SECTIONS) - baseBand;
        if (bit < 0 || bit >= 64) return;
        long mask = 1L << bit;
        cull.eligible &= ~mask;
        cull.revealSerial = serialCounter;
        if ((cull.culled & mask) == 0) return;
        cull.culled &= ~mask;
        recount(cull, terrain.findColumn(cx, cz));
        markChanged(cull);
    }

    /** Whether the published flood entered this section. */
    private boolean reached(int cx, int cz, int sy) {
        return (published.getOrDefault(pack3D(cx, cz, sy), 0) & SectionFaceConnectivity.ALL_FACES) != 0;
    }

    /** Whether the published flood entered this section or ended on one of its solid faces. */
    private boolean onScreen(int cx, int cz, int sy) {
        return (published.getOrDefault(pack3D(cx, cz, sy), 0)
                & (SectionFaceConnectivity.ALL_FACES | STATE_SEEN)) != 0;
    }

    // --- geometry helpers ---

    private static long faceMask(TerrainState.SectionEntry section, int face) {
        if (section == null) return -1L;
        switch (face) {
            case SectionFaceConnectivity.FACE_TOP: return section.topFaceMask;
            case SectionFaceConnectivity.FACE_BOTTOM: return section.bottomFaceMask;
            case SectionFaceConnectivity.FACE_EAST: return section.eastFaceMask;
            case SectionFaceConnectivity.FACE_WEST: return section.westFaceMask;
            case SectionFaceConnectivity.FACE_SOUTH: return section.southFaceMask;
            default: return section.northFaceMask;
        }
    }

    /** Whether the boundary leaving {@code from} through {@code face} has an opening on both sides. */
    static boolean boundaryOpen(TerrainState.SectionEntry from, TerrainState.SectionEntry to, int face) {
        return (faceMask(from, face) & faceMask(to, SectionFaceConnectivity.opposite(face))) != 0;
    }

    static long pack3D(int cx, int cz, int sy) {
        return ((long) (cx & 0xFFFFFFL) << 40)
                | ((long) (cz & 0xFFFFFFL) << 16)
                | (sy & 0xFFFFL);
    }
}
