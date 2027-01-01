/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.MeshInfoSurfaceTriangles;
import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.TerrainMaterialSet;
import com.nvidia.rtxremix.core.terrain.TerrainSectionSnapshot;
import com.nvidia.rtxremix.core.terrain.lod.FarColumnDetail;
import com.nvidia.rtxremix.core.terrain.lod.FarFace;
import com.nvidia.rtxremix.core.terrain.lod.FarSurfaceInput;
import com.nvidia.rtxremix.core.terrain.lod.FarSurfaceMesher;
import com.nvidia.rtxremix.core.terrain.lod.FarSurfaceQuads;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshSurface;
import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionMeshData;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds a column's far-terrain mesh from the section captures it already has,
 * meshed by {@link FarSurfaceMesher}.
 *
 * <p>For every block column it takes the highest upward-facing captured quad
 * that covers most of the block, which is the top face of the highest solid or
 * fluid block, and reuses that quad's material bucket, sprite bounds, UVs and
 * tint, so the far surface uses the same materials as the full mesh. Merged
 * quads repeat their sprite through the vertex texcoord bounds, the runtime's
 * atlas wrapping. Where the top is translucent (water, ice, glass) it also
 * meshes the highest opaque top below it, so shallow water still shows its bed.
 *
 * <p>Skirts show what a cliff shows: their top block in the side face captured
 * for the top block, and below that the side face of the highest captured
 * block under it. A cell with no exposed side borrows what another cell with
 * the same top showed, then the column's most common subsurface, then its top.
 *
 * <p>Canopy quads, those {@link DirectQuadWriter#FLAG_CANOPY} marks (leaves,
 * logs and the like), are not ground: the ground top is the highest other top,
 * and the canopy is meshed as a separate layer: a crown with skirts at most
 * {@link #CANOPY_MAX_DEPTH} blocks deep, standing on a narrower body that
 * reaches the ground ({@link #canopyBody}), so trees neither become pillars nor
 * float over the paler ground seen under them. Ground
 * hidden under a trunk or resting leaves takes its height from the lowest
 * canopy side face there and its look from the nearest visible ground.
 *
 * <p>Caves, overhang undersides, block entities, entities and lights are left
 * out by construction. Runs on mesh-build workers, each with its own mesher;
 * the caller holds a reference on every snapshot for the duration.
 */
public final class LodColumnBuilder {

    /** Smallest share of a block an upward quad must cover to count as its top. */
    static final float MIN_TOP_AREA = 0.2f;
    static final float MIN_UP_NORMAL = 0.7f;
    /** Largest vertical normal component of a quad sampled as a side face. */
    static final float MAX_SIDE_NORMAL = 0.3f;
    /** Deepest a canopy skirt drops below the canopy top. */
    static final int CANOPY_MAX_DEPTH = 3;
    /**
     * Highest a canopy top may stand over the column's highest ground; above
     * this it is taken for bad data and dropped (the ground under it stays).
     * Measured against the column, not the cell, so leaves overhanging a cliff
     * from a plateau tree stay.
     */
    static final int MAX_CANOPY_RISE = 40;
    private static final Logger LOGGER = LoggerFactory.getLogger(LodColumnBuilder.class);
    private static final long CLAMP_WARN_INTERVAL_NANOS = 10_000_000_000L;
    private static final AtomicLong lastClampWarn = new AtomicLong(System.nanoTime() - CLAMP_WARN_INTERVAL_NANOS);
    /** Neighbour steps a hidden ground cell searches for visible ground to copy. */
    private static final int GROUND_FILL_PASSES = 16;
    private static final float EPSILON = 0.01f;
    /**
     * Blocks a skirt drops where the neighbouring column's surface is unknown or
     * drawn in full detail: deep enough to close cave mouths and cliff faces the
     * full-detail neighbour exposes below its surface.
     */
    static final int UNKNOWN_SKIRT_DEPTH = 64;
    /**
     * Least a skirt drops toward a neighbour cell whose height is not known
     * while the neighbour is not drawn in full detail: nothing there yet, no
     * surface there, or past the horizon. Such a skirt also always reaches the
     * column's own lowest solid ground, so a hill on the column is closed down
     * to the ground around it and never floats as a shell, while no wall drops
     * past the column's own ground into a neighbour that arrives later; the
     * column is re-meshed when the neighbour's heights arrive.
     */
    static final int ABSENT_SKIRT_DEPTH = 4;
    /**
     * Neighbour edge, by identity, of a neighbour that is absent rather than
     * drawn in full detail: its skirts reach the column's lowest solid ground
     * ({@link #ABSENT_SKIRT_DEPTH} at least) instead of dropping
     * {@link #UNKNOWN_SKIRT_DEPTH}. Never written to.
     */
    static final int[] ABSENT_EDGE = absentEdge();
    /** Material ids at or above this mark land cells in the floor pass. */
    private static final int LAND_MATERIAL_BASE = 1 << 20;
    private static final int STRIDE = HardcodedVertex.STRIDE;
    /** Low tint bits ignored when merging, so a biome blend gradient still merges. */
    private static final int COLOR_MERGE_MASK = 0xFFF8F8F8;
    private static final int[] SIDES = {FarFace.NORTH, FarFace.SOUTH, FarFace.WEST, FarFace.EAST};
    /**
     * Bucket of far water drawn without the rippled normal map, past
     * {@link FarColumnDetail#FLAT_WATER_BLOCKS}; resolved by
     * {@link TerrainMaterialSet#materialForBucket}.
     */
    public static final String FLAT_WATER_BUCKET = TerrainMaterialSet.FLAT_WATER_BUCKET;

    /** One mesher, input and output per worker thread; none of them is thread safe. */
    private static final class Workspace {
        final FarSurfaceMesher mesher = new FarSurfaceMesher(UNKNOWN_SKIRT_DEPTH);
        final FarSurfaceInput input = new FarSurfaceInput();
        final FarSurfaceQuads quads = new FarSurfaceQuads(FarSurfaceQuads.MAX_QUADS_PER_COLUMN);
    }

    private static final ThreadLocal<Workspace> WORKSPACE = ThreadLocal.withInitial(Workspace::new);

    private static int[] absentEdge() {
        int[] edge = new int[FarSurfaceInput.SIZE];
        Arrays.fill(edge, FarSurfaceInput.UNKNOWN);
        return edge;
    }

    /** The pages, the triangle count, and the heights neighbours mesh against. */
    public static final class Result {
        private final BlockMeshBuilder.MeshPage[] pages;
        private final int triangles;
        private final int[] heights;
        private final int[] solidHeights;

        Result(BlockMeshBuilder.MeshPage[] pages, int triangles, int[] heights, int[] solidHeights) {
            this.pages = pages;
            this.triangles = triangles;
            this.heights = heights;
            this.solidHeights = solidHeights;
        }

        public BlockMeshBuilder.MeshPage[] pages() { return pages; }
        public int triangles() { return triangles; }
        /** Top-face heights by {@code z * 16 + x}, {@link FarSurfaceInput#NO_SURFACE} where none. */
        public int[] heights() { return heights; }
        /**
         * The solid ground by {@code z * 16 + x}: the bed under water, the top
         * elsewhere, {@link FarSurfaceInput#NO_SURFACE} where none or not found.
         */
        public int[] solidHeights() { return solidHeights; }
    }

    /** One block column's chosen top quad. */
    static final class Layer {
        final float[] height = new float[FarSurfaceInput.CELLS];
        final String[] bucket = new String[FarSurfaceInput.CELLS];
        final int[] category = new int[FarSurfaceInput.CELLS];
        final int[] color = new int[FarSurfaceInput.CELLS];
        final int[] boundsMin = new int[FarSurfaceInput.CELLS];
        final int[] boundsMax = new int[FarSurfaceInput.CELLS];
        final float[] u0 = new float[FarSurfaceInput.CELLS];
        final float[] v0 = new float[FarSurfaceInput.CELLS];
        final float[] du = new float[FarSurfaceInput.CELLS];
        final float[] dv = new float[FarSurfaceInput.CELLS];

        Layer() {
            Arrays.fill(height, Float.NaN);
        }

        void clear(int cell) {
            height[cell] = Float.NaN;
            bucket[cell] = null;
        }

        /** Copies cell {@code from} of {@code source} into cell {@code to} at height {@code y}. */
        void copy(Layer source, int from, int to, float y) {
            set(to, y, source.bucket[from], source.category[from], source.color[from],
                    source.boundsMin[from], source.boundsMax[from], source.u0[from], source.v0[from],
                    source.du[from], source.dv[from]);
        }

        boolean present(int cell) {
            return !Float.isNaN(height[cell]);
        }

        /** The top-face plane as the mesher's integer height. */
        int blockHeight(int cell) {
            return present(cell) ? Math.round(height[cell]) : FarSurfaceInput.NO_SURFACE;
        }

        void set(int cell, float y, String bucketKey, int cat, int tint, int bMin, int bMax,
                 float minU, float minV, float spanU, float spanV) {
            height[cell] = y;
            bucket[cell] = bucketKey;
            category[cell] = cat;
            color[cell] = tint;
            boundsMin[cell] = bMin;
            boundsMax[cell] = bMax;
            u0[cell] = minU;
            v0[cell] = minV;
            du[cell] = spanU;
            dv[cell] = spanV;
        }
    }

    /**
     * Everything a far column is meshed from. {@code top} is the ground surface,
     * {@code floor} the bed under translucent tops, {@code side} and
     * {@code subsurface} the looks of its skirts (their heights only rank
     * candidates), and {@code canopy} the tree layer above the ground with its
     * skirt floor in {@code canopyBottom}, {@link FarSurfaceInput#NO_SURFACE}
     * for the default depth.
     */
    static final class Layers {
        final Layer top = new Layer();
        final Layer floor = new Layer();
        final Layer side = new Layer();
        final Layer subsurface = new Layer();
        final Layer canopy = new Layer();
        final int[] canopyBottom = new int[FarSurfaceInput.CELLS];
        /** Sampling scratch: the lowest canopy side face, where hidden ground starts. */
        final float[] canopyLow = new float[FarSurfaceInput.CELLS];
        /** Sampling scratch: the highest canopy underside below the canopy top. */
        final float[] canopyUnder = new float[FarSurfaceInput.CELLS];

        Layers() {
            Arrays.fill(canopyBottom, FarSurfaceInput.NO_SURFACE);
            Arrays.fill(canopyLow, Float.NaN);
            Arrays.fill(canopyUnder, Float.NaN);
        }
    }

    /** A merged look: what the mesher compares as a material id and what the vertices carry. */
    static final class Appearance {
        final String bucket;
        final int category;
        final int color;
        final int boundsMin;
        final int boundsMax;
        final float u0;
        final float v0;
        final float du;
        final float dv;
        /** Water UVs are world positions over the tile size, continuous across blocks. */
        final boolean worldAligned;

        Appearance(Layer layer, int cell) {
            this.bucket = layer.bucket[cell];
            this.category = layer.category[cell];
            this.color = layer.color[cell];
            this.boundsMin = layer.boundsMin[cell];
            this.boundsMax = layer.boundsMax[cell];
            this.u0 = layer.u0[cell];
            this.v0 = layer.v0[cell];
            this.du = layer.du[cell];
            this.dv = layer.dv[cell];
            this.worldAligned = isWaterBucket(bucket);
        }

        boolean matches(Layer layer, int cell) {
            if (layer.category[cell] != category
                    || (layer.color[cell] & COLOR_MERGE_MASK) != (color & COLOR_MERGE_MASK)
                    || layer.boundsMin[cell] != boundsMin
                    || layer.boundsMax[cell] != boundsMax
                    || layer.du[cell] != du
                    || layer.dv[cell] != dv
                    || !Objects.equals(layer.bucket[cell], bucket)) {
                return false;
            }
            return worldAligned || (layer.u0[cell] == u0 && layer.v0[cell] == v0);
        }
    }

    public Result build(int chunkX, int chunkZ, List<TerrainSectionSnapshot> sections,
                        int[][] neighbourEdges, int downsample, TerrainMaterialSet materials) {
        return build(chunkX, chunkZ, sections, neighbourEdges, downsample, FarColumnDetail.ALL, materials);
    }

    /** As {@link #build}, keeping only the {@link FarColumnDetail} flags in {@code detail}. */
    public Result build(int chunkX, int chunkZ, List<TerrainSectionSnapshot> sections,
                        int[][] neighbourEdges, int downsample, int detail,
                        TerrainMaterialSet materials) {
        Objects.requireNonNull(materials, "materials");
        Layers layers = new Layers();
        sample(chunkX, chunkZ, sections, layers);
        return mesh(chunkX, chunkZ, layers, neighbourEdges, downsample, detail,
                materials::materialForBucket);
    }

    /**
     * @param neighbourEdges heights of the cells just outside this column, indexed
     *                       north, south, west, east as {@link FarSurfaceInput} expects:
     *                       entries 0 to 3 the neighbours' tops (water surfaces
     *                       included) and, optionally, entries 4 to 7 their solid
     *                       ground (the bed under water). Null or a null entry where
     *                       the neighbour is drawn in full detail and its heights are
     *                       not known (deep skirt), or {@link #ABSENT_EDGE} where it is
     *                       not there (skirt to the column's lowest ground). Unknown
     *                       cells of a known edge are treated as absent.
     */
    Result build(int chunkX, int chunkZ, List<TerrainSectionSnapshot> sections,
                 int[][] neighbourEdges, int downsample,
                 Function<String, RemixMaterial> materialResolver) {
        Layers layers = new Layers();
        sample(chunkX, chunkZ, sections, layers);
        return mesh(chunkX, chunkZ, layers, neighbourEdges, downsample, FarColumnDetail.ALL,
                materialResolver);
    }

    /**
     * Meshes layers filled by someone other than {@link #sample}, as the
     * extended horizon does from its cache, exactly as a loaded column's far
     * mesh is meshed.
     */
    Result buildFromLayers(int chunkX, int chunkZ, Layers layers,
                           int[][] neighbourEdges, int downsample, int detail,
                           Function<String, RemixMaterial> materialResolver) {
        return mesh(chunkX, chunkZ, layers, neighbourEdges, downsample, detail, materialResolver);
    }

    /**
     * Picks each block column's ground, bed, skirt and canopy quads from the
     * captured surfaces: tops first, then the side faces and canopy undersides
     * measured against them, then hidden ground under the canopy.
     */
    static void sample(int chunkX, int chunkZ, List<TerrainSectionSnapshot> sections, Layers layers) {
        for (TerrainSectionSnapshot snapshot : sections) {
            if (snapshot.xOff() != chunkX * 16 || snapshot.zOff() != chunkZ * 16) {
                throw new IllegalArgumentException("Section snapshot does not belong to chunk column ("
                        + chunkX + "," + chunkZ + ")");
            }
        }
        for (int pass = 0; pass < 2; pass++) {
            for (TerrainSectionSnapshot snapshot : sections) {
                if (!(snapshot.data() instanceof SectionMeshData)) continue;
                SectionMeshData data = (SectionMeshData) snapshot.data();
                if (data.isEmpty()) continue;
                for (SectionMeshData.Surface surface : data.surfaces()) {
                    int category = surface.category();
                    if (category == TerrainCategory.OVERLAY
                            || category < 0 || category >= TerrainCategory.COUNT) {
                        continue;
                    }
                    if (pass == 0) {
                        sampleTops(surface, snapshot.yOff(), layers);
                    } else {
                        sampleSides(surface, snapshot.yOff(), layers);
                    }
                }
            }
        }
        fillHiddenGround(layers);
    }

    /** Bounds of one captured quad, reused across quads. */
    private static final class QuadBounds {
        float minX, maxX, minY, maxY, minZ, maxZ, minU, maxU, minV, maxV;
        int color, boundsMin, boundsMax;

        void read(ByteBuffer vertices, int base) {
            minX = minY = minZ = minU = minV = Float.MAX_VALUE;
            maxX = maxY = maxZ = maxU = maxV = -Float.MAX_VALUE;
            for (int v = 0; v < 4; v++) {
                int o = base + v * STRIDE;
                float x = vertices.getFloat(o);
                float y = vertices.getFloat(o + 4);
                float z = vertices.getFloat(o + 8);
                float u = vertices.getFloat(o + 24);
                float tv = vertices.getFloat(o + 28);
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                minZ = Math.min(minZ, z);
                maxZ = Math.max(maxZ, z);
                minU = Math.min(minU, u);
                maxU = Math.max(maxU, u);
                minV = Math.min(minV, tv);
                maxV = Math.max(maxV, tv);
            }
            color = vertices.getInt(base + 32);
            boundsMin = vertices.getInt(base + 36);
            boundsMax = vertices.getInt(base + 40);
        }

        /** The block column the quad's block sits in, offset against its normal, or -1. */
        int cell(float nx, float nz) {
            int x = (int) Math.floor((minX + maxX) * 0.5f - nx * 0.5f);
            int z = (int) Math.floor((minZ + maxZ) * 0.5f - nz * 0.5f);
            if (x < 0 || x >= 16 || z < 0 || z >= 16) return -1;
            return z * 16 + x;
        }
    }

    private static final ThreadLocal<QuadBounds> BOUNDS = ThreadLocal.withInitial(QuadBounds::new);

    private static boolean isCanopy(ByteBuffer vertices, int base) {
        return (vertices.getInt(base + DirectQuadWriter.VERTEX_FLAGS_OFFSET)
                & DirectQuadWriter.FLAG_CANOPY) != 0;
    }

    /** Ground and bed tops, canopy tops, and the lowest canopy side faces. */
    private static void sampleTops(SectionMeshData.Surface surface, int yOff, Layers layers) {
        ByteBuffer vertices = surface.vertexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int quads = surface.vertexCount() / 4;
        int category = surface.category();
        QuadBounds b = BOUNDS.get();
        for (int q = 0; q < quads; q++) {
            int base = q * 4 * STRIDE;
            float ny = vertices.getFloat(base + 16);
            boolean canopy = isCanopy(vertices, base);
            if (ny < MIN_UP_NORMAL) {
                if (!canopy || Math.abs(ny) > MAX_SIDE_NORMAL) continue;
                b.read(vertices, base);
                int cell = b.cell(vertices.getFloat(base + 12), vertices.getFloat(base + 20));
                if (cell < 0) continue;
                float low = b.minY + yOff;
                if (Float.isNaN(layers.canopyLow[cell]) || low < layers.canopyLow[cell]) {
                    layers.canopyLow[cell] = low;
                }
                continue;
            }
            b.read(vertices, base);
            if ((b.maxX - b.minX) * (b.maxZ - b.minZ) < MIN_TOP_AREA) continue;
            int cell = b.cell(0f, 0f);
            if (cell < 0) continue;
            float y = (b.minY + b.maxY) * 0.5f + yOff;
            // Per-block UV extent: a full face spans its sprite once per block.
            float spanU = (b.maxU - b.minU) / Math.max(1e-3f, b.maxX - b.minX);
            float spanV = (b.maxV - b.minV) / Math.max(1e-3f, b.maxZ - b.minZ);
            if (canopy) {
                Layer layer = layers.canopy;
                if (!layer.present(cell) || y > layer.height[cell]) {
                    layer.set(cell, y, surface.bucketKey(), category, b.color, b.boundsMin, b.boundsMax,
                            b.minU, b.minV, spanU, spanV);
                }
                continue;
            }
            Layer top = layers.top;
            if (!top.present(cell) || y > top.height[cell]) {
                top.set(cell, y, surface.bucketKey(), category, b.color, b.boundsMin, b.boundsMax,
                        b.minU, b.minV, spanU, spanV);
            }
            Layer floor = layers.floor;
            if (category != TerrainCategory.TRANSLUCENT
                    && (!floor.present(cell) || y > floor.height[cell])) {
                floor.set(cell, y, surface.bucketKey(), category, b.color, b.boundsMin, b.boundsMax,
                        b.minU, b.minV, spanU, spanV);
            }
        }
    }

    /**
     * Side faces of the ground's top block and of the blocks under it, and the
     * canopy undersides below each canopy top.
     */
    private static void sampleSides(SectionMeshData.Surface surface, int yOff, Layers layers) {
        ByteBuffer vertices = surface.vertexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int quads = surface.vertexCount() / 4;
        int category = surface.category();
        QuadBounds b = BOUNDS.get();
        for (int q = 0; q < quads; q++) {
            int base = q * 4 * STRIDE;
            float ny = vertices.getFloat(base + 16);
            boolean canopy = isCanopy(vertices, base);
            if (canopy) {
                if (ny > -MIN_UP_NORMAL) continue;
                b.read(vertices, base);
                int cell = b.cell(0f, 0f);
                if (cell < 0 || !layers.canopy.present(cell)) continue;
                float y = (b.minY + b.maxY) * 0.5f + yOff;
                if (y < layers.canopy.height[cell] - EPSILON
                        && (Float.isNaN(layers.canopyUnder[cell]) || y > layers.canopyUnder[cell])) {
                    layers.canopyUnder[cell] = y;
                }
                continue;
            }
            if (Math.abs(ny) > MAX_SIDE_NORMAL) continue;
            float nx = vertices.getFloat(base + 12);
            float nz = vertices.getFloat(base + 20);
            b.read(vertices, base);
            float width = Math.max(b.maxX - b.minX, b.maxZ - b.minZ);
            float tall = b.maxY - b.minY;
            if (width * tall < MIN_TOP_AREA) continue;
            int cell = b.cell(nx, nz);
            if (cell < 0) continue;
            Layer top = layers.top;
            if (!top.present(cell) || top.category[cell] == TerrainCategory.TRANSLUCENT) continue;
            float ground = top.height[cell];
            float high = b.maxY + yOff;
            float low = b.minY + yOff;
            Layer target;
            if (high <= ground + EPSILON && low < ground - 0.5f && high > ground - 0.5f) {
                target = layers.side;
            } else if (high <= ground - 1f + EPSILON) {
                target = layers.subsurface;
            } else {
                continue;
            }
            if (target.present(cell) && high <= target.height[cell]) continue;
            float spanU = (b.maxU - b.minU) / Math.max(1e-3f, width);
            float spanV = (b.maxV - b.minV) / Math.max(1e-3f, tall);
            target.set(cell, high, surface.bucketKey(), category, b.color, b.boundsMin, b.boundsMax,
                    b.minU, b.minV, spanU, spanV);
        }
    }

    /**
     * Gives canopy cells with no visible ground a ground top: at the lowest
     * canopy side face there, else the neighbour's height, in the look of the
     * nearest visible ground. Sets the canopy skirt floors from the undersides.
     */
    private static void fillHiddenGround(Layers layers) {
        Layer top = layers.top;
        Layer canopy = layers.canopy;
        for (int pass = 0; pass < GROUND_FILL_PASSES; pass++) {
            boolean changed = false;
            boolean missing = false;
            for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
                if (top.present(cell) || !canopy.present(cell)) continue;
                missing = true;
                int source = visibleGroundNeighbour(top, cell);
                if (source < 0) continue;
                float hint = layers.canopyLow[cell];
                float y = !Float.isNaN(hint) && hint < canopy.height[cell] - EPSILON
                        ? hint : Math.min(top.height[source], canopy.height[cell] - 1f);
                top.copy(top, source, cell, y);
                if (layers.side.present(source)) layers.side.copy(layers.side, source, cell, y);
                if (layers.subsurface.present(source)) {
                    layers.subsurface.copy(layers.subsurface, source, cell, y - 1f);
                }
                changed = true;
            }
            if (!changed || !missing) break;
        }
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            float under = layers.canopyUnder[cell];
            if (canopy.present(cell) && !Float.isNaN(under)) {
                layers.canopyBottom[cell] = Math.max(Math.round(under),
                        canopy.blockHeight(cell) - CANOPY_MAX_DEPTH);
            }
        }
    }

    private static int visibleGroundNeighbour(Layer top, int cell) {
        int x = cell & 15;
        int z = cell >> 4;
        for (int side = 0; side < 4; side++) {
            int nx = x + (side == 2 ? -1 : side == 3 ? 1 : 0);
            int nz = z + (side == 0 ? -1 : side == 1 ? 1 : 0);
            if (nx < 0 || nx >= 16 || nz < 0 || nz >= 16) continue;
            int neighbour = nz * 16 + nx;
            if (top.present(neighbour) && top.category[neighbour] != TerrainCategory.TRANSLUCENT) {
                return neighbour;
            }
        }
        return -1;
    }

    /**
     * Drops canopy at or below the ground, makes canopy with no ground under it
     * the ground, as before canopy was told apart, and bounds every canopy skirt
     * floor to between the ground and one block under the canopy top. Drops
     * canopy more than {@link #MAX_CANOPY_RISE} over the column's highest ground.
     */
    static void settleCanopy(int chunkX, int chunkZ, Layers layers) {
        Layer top = layers.top;
        Layer canopy = layers.canopy;
        int highestGround = FarSurfaceInput.NO_SURFACE;
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            highestGround = Math.max(highestGround, top.blockHeight(cell));
        }
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            if (!canopy.present(cell)) continue;
            if (!top.present(cell)) {
                top.copy(canopy, cell, cell, canopy.height[cell]);
                canopy.clear(cell);
                layers.side.clear(cell);
                layers.subsurface.clear(cell);
                continue;
            }
            int canopyTop = canopy.blockHeight(cell);
            int ground = top.blockHeight(cell);
            if (canopyTop <= ground) {
                canopy.clear(cell);
                continue;
            }
            // shortcut: a floating canopy plate was seen in the sky near spawn and its source
            // was not found; this hides any such plate and logs its column, find the source then.
            if (canopyTop - highestGround > MAX_CANOPY_RISE) {
                warnClamped(chunkX, chunkZ, cell, highestGround, canopyTop);
                canopy.clear(cell);
                continue;
            }
            int bottom = layers.canopyBottom[cell];
            if (bottom == FarSurfaceInput.NO_SURFACE) bottom = canopyTop - CANOPY_MAX_DEPTH;
            bottom = Math.max(bottom, Math.max(ground, canopyTop - CANOPY_MAX_DEPTH));
            layers.canopyBottom[cell] = Math.min(bottom, canopyTop - 1);
        }
    }

    private static void warnClamped(int chunkX, int chunkZ, int cell, int ground, int canopyTop) {
        long now = System.nanoTime();
        long last = lastClampWarn.get();
        if (now - last < CLAMP_WARN_INTERVAL_NANOS || !lastClampWarn.compareAndSet(last, now)) return;
        LOGGER.warn("Far canopy dropped: top {} is {} blocks over the column's highest ground {} at block ({}, {}) of chunk ({}, {})",
                canopyTop, canopyTop - ground, ground, chunkX * 16 + (cell & 15), chunkZ * 16 + (cell >> 4),
                chunkX, chunkZ);
    }

    private static boolean isWaterBucket(String bucket) {
        return bucket != null && (bucket.equals("water") || bucket.equals("water_sss")
                || bucket.equals(TerrainMaterialSet.STILL_WATER_BUCKET));
    }

    private static Result mesh(int chunkX, int chunkZ, Layers layers,
                               int[][] neighbourEdges, int downsample, int detail,
                               Function<String, RemixMaterial> materialResolver) {
        QuadCollector collector = collect(chunkX, chunkZ, layers, neighbourEdges, downsample, detail);
        return collector.toResult(materialResolver, collector.heights, collector.solidHeights);
    }

    /** Meshes the layers into collected quads, before any mesh is made; tests read them. */
    static QuadCollector collect(int chunkX, int chunkZ, Layers layers,
                                 int[][] neighbourEdges, int downsample) {
        return collect(chunkX, chunkZ, layers, neighbourEdges, downsample, FarColumnDetail.ALL);
    }

    /**
     * As above, with the {@link FarColumnDetail} flags: without
     * {@link FarColumnDetail#CANOPY} the canopy pass is skipped (the ground
     * under it was already filled in), and without
     * {@link FarColumnDetail#RIPPLED_WATER} water goes to the flat water bucket.
     */
    static QuadCollector collect(int chunkX, int chunkZ, Layers layers,
                                 int[][] neighbourEdges, int downsample, int detail) {
        settleCanopy(chunkX, chunkZ, layers);
        Layer top = layers.top;
        Layer floor = layers.floor;
        List<Appearance> appearances = new ArrayList<>();
        int[] topApp = intern(top, appearances);
        int[] floorApp = intern(floor, appearances);
        int[] sideApp = intern(layers.side, appearances);
        int[] subApp = intern(layers.subsurface, appearances);
        int[] canopyApp = intern(layers.canopy, appearances);
        resolveSkirtLooks(top, topApp, sideApp, subApp, appearances.size());
        int[] heights = new int[FarSurfaceInput.CELLS];
        int[] solid = new int[FarSurfaceInput.CELLS];
        boolean[] water = new boolean[FarSurfaceInput.CELLS];
        boolean anyFloor = false;
        boolean anyCanopy = false;
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            heights[cell] = top.blockHeight(cell);
            water[cell] = top.present(cell) && top.category[cell] == TerrainCategory.TRANSLUCENT
                    && floor.present(cell) && floor.blockHeight(cell) < heights[cell];
            anyFloor |= water[cell];
            anyCanopy |= canopyApp[cell] >= 0;
            if (water[cell]) {
                solid[cell] = floor.blockHeight(cell);
            } else if (top.present(cell) && top.category[cell] == TerrainCategory.TRANSLUCENT) {
                solid[cell] = FarSurfaceInput.NO_SURFACE; // water with no bed found
            } else {
                solid[cell] = heights[cell];
            }
        }
        // The column's lowest ground: skirts toward unknown cells reach at least this.
        int lowest = Integer.MAX_VALUE;
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            int ground = solid[cell] != FarSurfaceInput.NO_SURFACE ? solid[cell] : heights[cell];
            if (ground != FarSurfaceInput.NO_SURFACE) lowest = Math.min(lowest, ground);
        }
        int[][] topEdges = new int[4][];
        int[][] solidEdges = new int[4][];
        int[] edgeDepths = new int[4];
        int[] edgeFloors = new int[4];
        for (int i = 0; i < 4; i++) {
            int[] topEdge = neighbourEdges == null ? null : neighbourEdges[i];
            int[] solidEdge = neighbourEdges == null || neighbourEdges.length < 8
                    ? null : neighbourEdges[4 + i];
            boolean absent = topEdge == ABSENT_EDGE || topEdge == null && solidEdge == ABSENT_EDGE;
            boolean fullDetail = topEdge == null && !absent;
            edgeDepths[i] = fullDetail ? UNKNOWN_SKIRT_DEPTH : ABSENT_SKIRT_DEPTH;
            edgeFloors[i] = fullDetail ? Integer.MAX_VALUE : lowest;
            topEdges[i] = absent ? null : topEdge;
            // Without the neighbour's ground, its water surface would stand in for it.
            solidEdges[i] = absent || solidEdge == ABSENT_EDGE ? null : solidEdge;
            // Water beside the column: its land needs shore walls down to that bed.
            if (topEdges[i] != null && solidEdges[i] != null) {
                for (int k = 0; k < FarSurfaceInput.SIZE; k++) {
                    int t = topEdges[i][k];
                    int g = solidEdges[i][k];
                    if (t != FarSurfaceInput.NO_SURFACE && g != FarSurfaceInput.NO_SURFACE && g < t) {
                        anyFloor = true;
                        break;
                    }
                }
            }
        }

        Workspace ws = WORKSPACE.get();
        QuadCollector collector = new QuadCollector(chunkX, chunkZ, appearances,
                (detail & FarColumnDetail.RIPPLED_WATER) == 0);

        // Surface pass: the ground top of every block column, skirted in its side
        // and subsurface looks.
        FarSurfaceInput input = ws.input;
        input.clear();
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            if (topApp[cell] >= 0) {
                input.set(cell & 15, cell >> 4, heights[cell], topApp[cell], sideApp[cell], subApp[cell]);
                // Water stands on its bed: its walls stop there, and the bed pass
                // closes what lies below, so water never hangs a wall into the
                // sea of a neighbour or down past its own ground.
                if (water[cell]) input.setSkirtFloor(cell & 15, cell >> 4, solid[cell]);
            }
        }
        for (int i = 0; i < SIDES.length; i++) {
            input.setNeighbourEdge(SIDES[i], topEdges[i]);
            input.setUnknownSkirtDepth(SIDES[i], edgeDepths[i]);
            input.setUnknownSkirtFloor(SIDES[i], edgeFloors[i]);
        }
        int quads = ws.mesher.mesh(input, downsample, ws.quads);
        for (int q = 0; q < quads; q++) {
            collector.add(ws.quads, q, ws.quads.material(q), Float.NaN);
        }

        // Bed pass under translucent tops, here or beside the column. Land cells
        // take part only so shore walls reach up to them; their tops and
        // land-to-land skirts are the surface pass's and are dropped here.
        if (anyFloor) {
            input.clear();
            for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
                if (water[cell]) {
                    input.set(cell & 15, cell >> 4, floor.blockHeight(cell), floorApp[cell]);
                } else if (topApp[cell] >= 0) {
                    input.set(cell & 15, cell >> 4, heights[cell], LAND_MATERIAL_BASE + topApp[cell],
                            LAND_MATERIAL_BASE + sideApp[cell], LAND_MATERIAL_BASE + subApp[cell]);
                }
            }
            // Across columns the bed meets the neighbour's ground: its bed under
            // water, its top on land.
            for (int i = 0; i < SIDES.length; i++) {
                input.setNeighbourEdge(SIDES[i], solidEdges[i]);
                input.setUnknownSkirtDepth(SIDES[i], edgeDepths[i]);
            input.setUnknownSkirtFloor(SIDES[i], edgeFloors[i]);
            }
            int floorQuads = ws.mesher.mesh(input, 1, ws.quads);
            for (int q = 0; q < floorQuads; q++) {
                int material = ws.quads.material(q);
                int face = ws.quads.face(q);
                if (material < LAND_MATERIAL_BASE) {
                    // Bed tops and bed-to-bed skirts, kept under the water surface.
                    int lower = lowerNeighbour(ws.quads, q, face);
                    float cap = lower >= 0 && water[lower] ? heights[lower] : Float.NaN;
                    collector.add(ws.quads, q, material, cap);
                    continue;
                }
                if (face == FarFace.UP) continue;
                int lower = lowerNeighbour(ws.quads, q, face);
                float cap;
                if (lower >= 0) {
                    if (!water[lower]) continue;
                    cap = heights[lower];
                } else {
                    // On the column border: a shore wall into the neighbour's water.
                    cap = borderWaterSurface(ws.quads, q, face, topEdges, solidEdges);
                    if (Float.isNaN(cap)) continue;
                }
                // A shore wall: only the part below the water surface is new.
                collector.add(ws.quads, q, material - LAND_MATERIAL_BASE, cap);
            }
        }

        // Canopy pass: the crowns, their skirts stopping at each cell's canopy
        // bottom rather than reaching down to the ground.
        if (anyCanopy && (detail & FarColumnDetail.CANOPY) != 0) {
            input.clear();
            for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
                if (canopyApp[cell] < 0) continue;
                int x = cell & 15;
                int z = cell >> 4;
                input.set(x, z, layers.canopy.blockHeight(cell), canopyApp[cell]);
                input.setSkirtFloor(x, z, layers.canopyBottom[cell]);
            }
            for (int side : SIDES) input.setNeighbourUnknown(side);
            int canopyQuads = ws.mesher.mesh(input, downsample, ws.quads);
            for (int q = 0; q < canopyQuads; q++) {
                collector.add(ws.quads, q, ws.quads.material(q), Float.NaN);
            }

            // Body pass: the walls from the crowns down to the ground.
            boolean[] body = canopyBody(layers.canopy);
            input.clear();
            for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
                if (!body[cell] || layers.canopyBottom[cell] <= heights[cell]) continue;
                int x = cell & 15;
                int z = cell >> 4;
                input.set(x, z, layers.canopyBottom[cell], canopyApp[cell]);
                input.setSkirtFloor(x, z, heights[cell]);
            }
            for (int side : SIDES) input.setNeighbourUnknown(side);
            int bodyQuads = ws.mesher.mesh(input, downsample, ws.quads);
            for (int q = 0; q < bodyQuads; q++) {
                if (ws.quads.face(q) == FarFace.UP) continue; // inside the crown
                collector.add(ws.quads, q, ws.quads.material(q), Float.NaN);
            }
        }
        collector.heights = heights;
        collector.solidHeights = solid;
        return collector;
    }

    /**
     * The canopy cells that reach the ground: those with canopy on all four
     * sides, so a crown keeps its overhang, and where a tree is too thin to have
     * one, its highest cell. Past the column's border canopy is taken to go on.
     */
    static boolean[] canopyBody(Layer canopy) {
        boolean[] body = new boolean[FarSurfaceInput.CELLS];
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            int x = cell & 15;
            int z = cell >> 4;
            body[cell] = canopy.present(cell)
                    && (x == 0 || canopy.present(cell - 1)) && (x == 15 || canopy.present(cell + 1))
                    && (z == 0 || canopy.present(cell - 16)) && (z == 15 || canopy.present(cell + 16));
        }
        boolean[] inner = body.clone();
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            if (!canopy.present(cell) || inner[cell]) continue;
            boolean stem = true;
            for (int z = Math.max(0, (cell >> 4) - 1); stem && z <= Math.min(15, (cell >> 4) + 1); z++) {
                for (int x = Math.max(0, (cell & 15) - 1); x <= Math.min(15, (cell & 15) + 1); x++) {
                    int near = z * 16 + x;
                    if (inner[near] || canopy.present(near)
                            && canopy.blockHeight(near) > canopy.blockHeight(cell)) {
                        stem = false;
                        break;
                    }
                }
            }
            body[cell] = stem;
        }
        return body;
    }

    /**
     * The highest water surface of the neighbour cells a border skirt faces,
     * or NaN where it faces no water: a known top above the neighbour's ground,
     * or above ground that was not found.
     */
    private static float borderWaterSurface(FarSurfaceQuads quads, int q, int face,
                                            int[][] topEdges, int[][] solidEdges) {
        int side = face - FarFace.NORTH;
        int[] tops = topEdges[side];
        if (tops == null) return Float.NaN;
        int[] grounds = solidEdges[side];
        boolean alongZ = face == FarFace.WEST || face == FarFace.EAST;
        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        for (int v = 0; v < 4; v++) {
            float t = alongZ ? quads.z(q, v) : quads.x(q, v);
            min = Math.min(min, t);
            max = Math.max(max, t);
        }
        float surface = Float.NaN;
        for (int i = Math.max(0, (int) Math.floor(min)); i < Math.min(16, (int) Math.ceil(max)); i++) {
            int top = tops[i];
            if (top == FarSurfaceInput.NO_SURFACE) continue;
            int ground = grounds == null ? FarSurfaceInput.NO_SURFACE : grounds[i];
            if (ground != FarSurfaceInput.NO_SURFACE && ground >= top) continue;
            if (Float.isNaN(surface) || top > surface) surface = top;
        }
        return surface;
    }

    /**
     * Fills in skirt looks for land cells without their own: the side a cell
     * with the same top showed, else the top itself; the subsurface a cell with
     * the same top showed, else the column's most common subsurface, else the
     * side. Translucent tops skirt in their own look.
     */
    static void resolveSkirtLooks(Layer top, int[] topApp, int[] sideApp, int[] subApp,
                                  int appearanceCount) {
        int[] learnedSide = new int[appearanceCount];
        int[] learnedSub = new int[appearanceCount];
        int[] subCounts = new int[appearanceCount];
        Arrays.fill(learnedSide, -1);
        Arrays.fill(learnedSub, -1);
        int commonSub = -1;
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            int t = topApp[cell];
            if (t < 0 || top.category[cell] == TerrainCategory.TRANSLUCENT) continue;
            if (sideApp[cell] >= 0 && learnedSide[t] < 0) learnedSide[t] = sideApp[cell];
            int sub = subApp[cell];
            if (sub >= 0) {
                if (learnedSub[t] < 0) learnedSub[t] = sub;
                subCounts[sub]++;
                if (commonSub < 0 || subCounts[sub] > subCounts[commonSub]
                        || (subCounts[sub] == subCounts[commonSub] && sub < commonSub)) {
                    commonSub = sub;
                }
            }
        }
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            int t = topApp[cell];
            if (t < 0) continue;
            if (top.category[cell] == TerrainCategory.TRANSLUCENT) {
                sideApp[cell] = t;
                subApp[cell] = t;
                continue;
            }
            if (sideApp[cell] < 0) sideApp[cell] = learnedSide[t] >= 0 ? learnedSide[t] : t;
            if (subApp[cell] < 0) {
                if (learnedSub[t] >= 0) {
                    subApp[cell] = learnedSub[t];
                } else if (commonSub >= 0) {
                    subApp[cell] = commonSub;
                } else {
                    subApp[cell] = sideApp[cell];
                }
            }
        }
    }

    /** The cell a skirt faces, inside this column, or -1. */
    private static int lowerNeighbour(FarSurfaceQuads quads, int q, int face) {
        if (face == FarFace.UP) return -1;
        float minX = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        for (int v = 0; v < 4; v++) {
            minX = Math.min(minX, quads.x(q, v));
            minZ = Math.min(minZ, quads.z(q, v));
        }
        int x = (int) Math.floor(minX) + Math.min(0, FarFace.normalX(face));
        int z = (int) Math.floor(minZ) + Math.min(0, FarFace.normalZ(face));
        if (x < 0 || x >= 16 || z < 0 || z >= 16) return -1;
        return z * 16 + x;
    }

    /** Assigns each present cell an appearance index, reusing matching ones. */
    private static int[] intern(Layer layer, List<Appearance> appearances) {
        int[] out = new int[FarSurfaceInput.CELLS];
        for (int cell = 0; cell < FarSurfaceInput.CELLS; cell++) {
            out[cell] = -1;
            if (!layer.present(cell)) continue;
            int found = -1;
            for (int i = 0; i < appearances.size(); i++) {
                if (appearances.get(i).matches(layer, cell)) {
                    found = i;
                    break;
                }
            }
            if (found < 0) {
                appearances.add(new Appearance(layer, cell));
                found = appearances.size() - 1;
            }
            out[cell] = found;
        }
        return out;
    }

    /** Collects mesher quads into one vertex stream per (category, bucket) group. */
    static final class QuadCollector {
        private final int worldX;
        private final int worldZ;
        private final List<Appearance> appearances;
        /** Water goes to {@link #FLAT_WATER_BUCKET}, one material for the whole far sea. */
        private final boolean flatWater;
        final List<Group> groups = new ArrayList<>();
        int[] heights;
        int[] solidHeights;

        QuadCollector(int chunkX, int chunkZ, List<Appearance> appearances) {
            this(chunkX, chunkZ, appearances, false);
        }

        QuadCollector(int chunkX, int chunkZ, List<Appearance> appearances, boolean flatWater) {
            this.worldX = chunkX * 16;
            this.worldZ = chunkZ * 16;
            this.appearances = appearances;
            this.flatWater = flatWater;
        }

        /**
         * Adds one quad. {@code capY}, when not NaN, lowers vertices above it to it,
         * and a quad left with no height is dropped.
         */
        void add(FarSurfaceQuads quads, int q, int appearance, float capY) {
            Appearance a = appearances.get(appearance);
            int face = quads.face(q);
            if (!Float.isNaN(capY) && face != FarFace.UP) {
                float minY = Float.MAX_VALUE;
                for (int v = 0; v < 4; v++) minY = Math.min(minY, quads.y(q, v));
                if (capY <= minY) return;
            }
            float nx = FarFace.normalX(face);
            float ny = FarFace.normalY(face);
            float nz = FarFace.normalZ(face);
            Group g = group(a);
            // The mesher winds (0,1,2),(0,2,3); the canonical index pattern is
            // (0,2,1),(0,3,2), so vertices go in as 0,3,2,1 to keep the winding.
            for (int k = 0; k < 4; k++) {
                int v = k == 0 ? 0 : 4 - k;
                float x = quads.x(q, v);
                float y = quads.y(q, v);
                float z = quads.z(q, v);
                float u = quads.u(q, v);
                float tv = quads.v(q, v);
                if (!Float.isNaN(capY) && face != FarFace.UP && y > capY) {
                    tv += y - capY; // side V is -y in block units
                    y = capY;
                }
                float outU;
                float outV;
                if (a.worldAligned) {
                    outU = (face == FarFace.UP ? worldX + u : u) * a.du;
                    outV = (face == FarFace.UP ? worldZ + tv : tv) * a.dv;
                } else {
                    outU = a.u0 + u * a.du;
                    outV = a.v0 + tv * a.dv;
                }
                g.vertex(x, y, z, nx, ny, nz, outU, outV, a);
            }
        }

        private Group group(Appearance a) {
            String bucket = flatWater && a.worldAligned ? FLAT_WATER_BUCKET : a.bucket;
            for (Group g : groups) {
                if (g.category == a.category && g.bucket.equals(bucket)) return g;
            }
            Group g = new Group(a.category, bucket);
            groups.add(g);
            return g;
        }

        Result toResult(Function<String, RemixMaterial> materialResolver, int[] heights,
                        int[] solidHeights) {
            List<BlockMeshBuilder.MeshPage> pages = new ArrayList<>();
            int triangles = 0;
            try {
                for (int category = 0; category < TerrainCategory.COUNT; category++) {
                    List<RemixMeshSurface> surfaces = new ArrayList<>();
                    try {
                        for (Group g : groups) {
                            if (g.category != category || g.vertexCount == 0) continue;
                            RemixMaterial material = materialResolver.apply(g.bucket);
                            if (material == null) continue;
                            surfaces.add(g.toSurface(material));
                            triangles += g.vertexCount / 2;
                        }
                        if (surfaces.isEmpty()) continue;
                        pages.add(new BlockMeshBuilder.MeshPage(category,
                                new RemixMesh(surfaces.toArray(new RemixMeshSurface[0]))));
                    } catch (RuntimeException | Error failure) {
                        for (RemixMeshSurface surface : surfaces) surface.disposeData();
                        throw failure;
                    }
                }
            } catch (RuntimeException | Error failure) {
                for (BlockMeshBuilder.MeshPage page : pages) page.mesh().disposeData();
                throw failure;
            }
            return new Result(pages.toArray(new BlockMeshBuilder.MeshPage[0]), triangles, heights,
                    solidHeights);
        }
    }

    /** A growable interleaved vertex stream for one material bucket. */
    static final class Group {
        final int category;
        final String bucket;
        float[] floats = new float[8 * 64];
        int[] ints = new int[3 * 64];
        int vertexCount;

        Group(int category, String bucket) {
            this.category = category;
            this.bucket = bucket;
        }

        void vertex(float x, float y, float z, float nx, float ny, float nz,
                    float u, float v, Appearance a) {
            if ((vertexCount + 1) * 8 > floats.length) {
                floats = Arrays.copyOf(floats, floats.length * 2);
                ints = Arrays.copyOf(ints, ints.length * 2);
            }
            int f = vertexCount * 8;
            floats[f] = x;
            floats[f + 1] = y;
            floats[f + 2] = z;
            floats[f + 3] = nx;
            floats[f + 4] = ny;
            floats[f + 5] = nz;
            floats[f + 6] = u;
            floats[f + 7] = v;
            int i = vertexCount * 3;
            ints[i] = a.color;
            ints[i + 1] = a.boundsMin;
            ints[i + 2] = a.boundsMax;
            vertexCount++;
        }

        RemixMeshSurface toSurface(RemixMaterial material) {
            int indexCount = vertexCount / 4 * 6;
            ByteBuffer vb = null;
            ByteBuffer ib = null;
            boolean transferred = false;
            try {
                vb = DirectBufferPool.acquire(vertexCount * STRIDE).order(ByteOrder.LITTLE_ENDIAN);
                ib = DirectBufferPool.acquire(indexCount * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
                for (int v = 0; v < vertexCount; v++) {
                    int o = v * STRIDE;
                    int f = v * 8;
                    for (int k = 0; k < 8; k++) vb.putFloat(o + k * 4, floats[f + k]);
                    int i = v * 3;
                    vb.putInt(o + 32, ints[i]);
                    vb.putInt(o + 36, ints[i + 1]);
                    vb.putInt(o + 40, ints[i + 2]);
                    for (int pad = 44; pad < STRIDE; pad += 4) vb.putInt(o + pad, 0);
                }
                BlockMeshBuilder.putCanonicalQuadIndices(ib, vertexCount);
                RemixMeshSurface surface = new RemixMeshSurface(material)
                        .setVertexData(vb, vertexCount)
                        .setIndexData(ib, indexCount)
                        .setFlags(MeshInfoSurfaceTriangles.TEXCOORD_BOUNDS);
                transferred = true;
                return surface;
            } finally {
                if (!transferred) {
                    DirectBufferPool.release(vb);
                    DirectBufferPool.release(ib);
                }
            }
        }
    }
}
