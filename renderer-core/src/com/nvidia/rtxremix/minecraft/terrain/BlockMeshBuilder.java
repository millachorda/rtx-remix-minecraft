/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.MeshInfoSurfaceTriangles;
import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.TerrainMaterialSet;
import com.nvidia.rtxremix.core.terrain.TerrainProfile;
import com.nvidia.rtxremix.core.terrain.TerrainSectionSnapshot;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import com.nvidia.rtxremix.minecraft.asset.RemixMesh;
import com.nvidia.rtxremix.minecraft.asset.RemixMeshSurface;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionMeshData;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Merges the section captures from one chunk column into category-specific,
 * byte-capped {@link RemixMesh} pages. Captured vertices are section-local;
 * the builder offsets them into column-local X and Z and world Y, and the
 * instance transform places each page relative to the render origin.
 */
public final class BlockMeshBuilder {

    private static final int STRIDE = HardcodedVertex.STRIDE; // 64
    private static final int VERTS_PER_QUAD = 4;
    private static final int INDICES_PER_QUAD = 6;
    private static final int BYTES_PER_CANONICAL_QUAD =
            VERTS_PER_QUAD * STRIDE + INDICES_PER_QUAD * Integer.BYTES;
    private static final int INITIAL_BUCKETS = 8;
    private static final long MIB = 1024L * 1024L;
    private static final long MIN_CONFIGURED_PAGE_BYTES = 256L * 1024L;
    private static final long DEFAULT_MAX_PAGE_BYTES = 8L * MIB;
    private static final long MAX_CONFIGURED_PAGE_BYTES = 64L * MIB;
    public static final int ALL_CATEGORY_MASK = TerrainCategory.ALL_MASK;
    private static volatile int[] canonicalIndexCache = new int[0];
    private static volatile int canonicalIndexCacheFilled;
    private final long maxPageBytes;

    /** Band of a page built without vertical banding: the whole column. */
    public static final int NO_BAND = Integer.MIN_VALUE;

    /**
     * One independently installable native mesh page, its render category, and
     * the vertical band of sections it covers ({@link #NO_BAND} for the whole
     * column). Bands let the occlusion cull hide sealed underground volumes one
     * instance at a time.
     */
    public static final class MeshPage {
        private final int category;
        private final RemixMesh mesh;
        private final int band;
        private final int cluster;

        public MeshPage(int category, RemixMesh mesh) {
            this(category, mesh, NO_BAND);
        }

        public MeshPage(int category, RemixMesh mesh, int band) {
            this(category, mesh, band, WindSway.STILL);
        }

        MeshPage(int category, RemixMesh mesh, int band, int cluster) {
            if (category < 0 || category >= TerrainCategory.COUNT) {
                throw new IllegalArgumentException("Invalid terrain mesh category " + category);
            }
            this.category = category;
            this.mesh = Objects.requireNonNull(mesh, "mesh");
            this.band = band;
            this.cluster = cluster;
        }

        /** The {@link WindSway} cluster the page is, or {@link WindSway#STILL}. */
        int cluster() {
            return cluster;
        }

        public int category() {
            return category;
        }

        public int band() {
            return band;
        }

        public RemixMesh mesh() {
            return mesh;
        }

        public long estimatedNativeBytes() {
            return mesh.estimatedNativeBytes();
        }
    }

    public BlockMeshBuilder() {
        this(configuredPageBytes());
    }

    BlockMeshBuilder(long maxPageBytes) {
        this.maxPageBytes = Math.max(BYTES_PER_CANONICAL_QUAD,
                Math.min(MAX_CONFIGURED_PAGE_BYTES, maxPageBytes));
    }

    /**
     * Builds Remix meshes for one 16x16 chunk column.
     * Returns byte-capped pages. Every page carries the category metadata
     * needed to create its instance independently on the render thread.
     */
    public MeshPage[] buildColumnMesh(int chunkX,
                                      int chunkZ,
                                      List<TerrainSectionSnapshot> sections,
                                      int categoryMask,
                                      TerrainMaterialSet materials) {
        return buildColumnMesh(chunkX, chunkZ, sections, categoryMask, materials, 0);
    }

    /**
     * Builds the column's pages split into vertical bands of
     * {@code bandSections} sections each; 0 or less builds whole-column pages.
     * A page never spans two bands, so each band can be hidden on its own.
     */
    public MeshPage[] buildColumnMesh(int chunkX,
                                      int chunkZ,
                                      List<TerrainSectionSnapshot> sections,
                                      int categoryMask,
                                      TerrainMaterialSet materials,
                                      int bandSections) {
        return buildColumnMesh(chunkX, chunkZ, sections, categoryMask, materials, bandSections, false);
    }

    /** As above; with {@code wind}, the quads it moves go to pages of their own, one per cluster. */
    MeshPage[] buildColumnMesh(int chunkX,
                               int chunkZ,
                               List<TerrainSectionSnapshot> sections,
                               int categoryMask,
                               TerrainMaterialSet materials,
                               int bandSections,
                               boolean wind) {
        Objects.requireNonNull(materials, "materials");
        return buildColumnMesh(chunkX, chunkZ, sections, categoryMask,
                materials::materialForBucket, bandSections, wind);
    }

    MeshPage[] buildColumnMesh(int chunkX,
                               int chunkZ,
                               List<TerrainSectionSnapshot> sections,
                               int categoryMask,
                               Function<String, RemixMaterial> materialResolver) {
        return buildColumnMesh(chunkX, chunkZ, sections, categoryMask, materialResolver, 0);
    }

    /** Band index of a section for a band height in sections, or {@link #NO_BAND}. */
    public static int bandOf(int sectionY, int bandSections) {
        return bandSections > 0 ? Math.floorDiv(sectionY, bandSections) : NO_BAND;
    }

    MeshPage[] buildColumnMesh(int chunkX,
                               int chunkZ,
                               List<TerrainSectionSnapshot> sections,
                               int categoryMask,
                               Function<String, RemixMaterial> materialResolver,
                               int bandSections) {
        return buildColumnMesh(chunkX, chunkZ, sections, categoryMask, materialResolver,
                bandSections, false);
    }

    MeshPage[] buildColumnMesh(int chunkX,
                               int chunkZ,
                               List<TerrainSectionSnapshot> sections,
                               int categoryMask,
                               Function<String, RemixMaterial> materialResolver,
                               int bandSections,
                               boolean wind) {
        Objects.requireNonNull(sections, "sections");
        Objects.requireNonNull(materialResolver, "materialResolver");
        validateCategoryMask(categoryMask);

        List<MeshPage> pages = new ArrayList<>();
        PageAccumulator accumulator = null;
        try (TerrainProfile.Scope buildScope = TerrainProfile.begin("buildColumnMesh")) {
            buildScope.captureCount(sections.size());
            int catCount = TerrainCategory.COUNT;
            int columnWorldX = chunkX * 16;
            int columnWorldZ = chunkZ * 16;
            SurfaceBucket[] buckets = new SurfaceBucket[INITIAL_BUCKETS];
            int bucketCount = 0;
            // shortcut: only a cutout rebuild reads this, so plants under a roof built
            // later stop at the column's next one; dirty cutout with solid if it shows.
            float[] roofs = wind ? WindSway.roofs(sections) : null;

            for (TerrainSectionSnapshot snapshot : sections) {
                if (snapshot.xOff() != columnWorldX || snapshot.zOff() != columnWorldZ) {
                    throw new IllegalArgumentException(
                            "Section snapshot does not belong to chunk column ("
                                    + chunkX + "," + chunkZ + ")");
                }
                if (!(snapshot.data() instanceof SectionMeshData)) {
                    continue;
                }
                SectionMeshData meshData = (SectionMeshData) snapshot.data();
                if (meshData.isEmpty()) continue;
                int band = bandOf(snapshot.yOff() >> 4, bandSections);

                for (SectionMeshData.Surface surf : meshData.surfaces()) {
                    int cat = surf.category();
                    if (cat < 0 || cat >= catCount || !categorySelected(categoryMask, cat)) continue;

                    String bucketKey = surf.bucketKey();
                    Map<Integer, SectionMeshData.Surface> pieces = wind && cat == TerrainCategory.CUTOUT
                            ? splitByCluster(surf, snapshot.yOff(), roofs)
                            : Map.of(WindSway.STILL, surf);
                    for (Map.Entry<Integer, SectionMeshData.Surface> piece : pieces.entrySet()) {
                        int cluster = piece.getKey();
                        int bucketIndex = findBucket(buckets, bucketCount, cat, bucketKey, band, cluster);
                        SurfaceBucket bucket;
                        if (bucketIndex >= 0) {
                            bucket = buckets[bucketIndex];
                        } else {
                            if (bucketCount == buckets.length) {
                                buckets = Arrays.copyOf(buckets, buckets.length * 2);
                            }
                            bucket = new SurfaceBucket(cat, bucketKey, band, cluster);
                            buckets[bucketCount++] = bucket;
                        }
                        bucket.add(piece.getValue(),
                                snapshot.xOff() - columnWorldX,
                                snapshot.yOff(),
                                snapshot.zOff() - columnWorldZ);
                    }
                }
            }

            int[] bands = distinctBands(buckets, bucketCount);
            int[] clusters = distinctClusters(buckets, bucketCount);
            for (int c = 0; c < catCount; c++) {
                if (!categorySelected(categoryMask, c)) continue;
                for (int band : bands) {
                    for (int cluster : clusters) {
                        accumulator = new PageAccumulator(c, band, cluster, pages, maxPageBytes);
                        for (int i = 0; i < bucketCount; i++) {
                            SurfaceBucket bucket = buckets[i];
                            if (bucket.category != c || bucket.band != band || bucket.cluster != cluster
                                    || bucket.count == 0) {
                                continue;
                            }

                            RemixMaterial mat = materialResolver.apply(bucket.key);
                            if (mat == null) continue;

                            requireCanonicalQuadIndices(bucket);
                            appendCanonicalPages(bucket, mat, accumulator);
                        }
                        accumulator.flush();
                        accumulator = null;
                    }
                }
            }
            buildScope.installCount(pages.size());
            return pages.toArray(new MeshPage[0]);
        } catch (RuntimeException | Error failure) {
            if (accumulator != null) accumulator.disposePending();
            for (MeshPage page : pages) {
                page.mesh().disposeData();
            }
            throw failure;
        }
    }

    /** The surface's quads by {@link WindSway} cluster, in order. */
    private static Map<Integer, SectionMeshData.Surface> splitByCluster(
            SectionMeshData.Surface surface, int yOff, float[] roofs) {
        ByteBuffer in = surface.vertexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
        int quadBytes = VERTS_PER_QUAD * STRIDE;
        int[] clusters = new int[surface.vertexCount() / VERTS_PER_QUAD];
        Map<Integer, Integer> counts = new TreeMap<>();
        for (int q = 0; q < clusters.length; q++) {
            clusters[q] = WindSway.cluster(in, q * quadBytes, yOff, roofs);
            counts.merge(clusters[q], 1, Integer::sum);
        }
        Map<Integer, SectionMeshData.Surface> pieces = new TreeMap<>();
        if (counts.size() == 1) {
            pieces.put(clusters[0], surface);
            return pieces;
        }
        Map<Integer, ByteBuffer> buffers = new HashMap<>();
        counts.forEach((cluster, quads) -> buffers.put(cluster,
                ByteBuffer.allocate(quads * quadBytes).order(ByteOrder.LITTLE_ENDIAN)));
        for (int q = 0; q < clusters.length; q++) {
            in.limit((q + 1) * quadBytes).position(q * quadBytes);
            buffers.get(clusters[q]).put(in);
            in.clear();
        }
        buffers.forEach((cluster, out) -> {
            out.flip();
            int quads = out.limit() / quadBytes;
            pieces.put(cluster, new SectionMeshData.Surface(surface.category(), surface.bucketKey(), out,
                    quads * VERTS_PER_QUAD, quads * INDICES_PER_QUAD, surface.canonicalQuadIndices()));
        });
        return pieces;
    }

    private static int[] distinctClusters(SurfaceBucket[] buckets, int bucketCount) {
        return Arrays.stream(buckets, 0, bucketCount).mapToInt(bucket -> bucket.cluster)
                .distinct().sorted().toArray();
    }

    // --- internals ---

    private static final class SurfaceBucket {
        final int category;
        final String key;
        final int band;
        final int cluster;
        SurfaceRef[] surfaces = new SurfaceRef[4];
        int count;
        int totalVerts;

        SurfaceBucket(int category, String key, int band, int cluster) {
            this.category = category;
            this.key = key;
            this.band = band;
            this.cluster = cluster;
        }

        void add(SectionMeshData.Surface surface, int xOff, int yOff, int zOff) {
            if (count == surfaces.length) {
                int next = count * 2;
                surfaces = Arrays.copyOf(surfaces, next);
            }
            surfaces[count] = new SurfaceRef(surface, xOff, yOff, zOff);
            count++;
            totalVerts += surface.vertexCount();
        }
    }

    private static final class PageAccumulator {
        private final int category;
        private final int band;
        private final int cluster;
        private final List<MeshPage> output;
        private final long maxPageBytes;
        private final List<RemixMeshSurface> surfaces = new ArrayList<>();
        private long bytes;

        PageAccumulator(int category, int band, int cluster, List<MeshPage> output, long maxPageBytes) {
            this.category = category;
            this.band = band;
            this.cluster = cluster;
            this.output = output;
            this.maxPageBytes = maxPageBytes;
        }

        void add(RemixMeshSurface surface, long surfaceBytes) {
            if (surfaceBytes <= 0 || surfaceBytes > maxPageBytes) {
                surface.disposeData();
                throw new IllegalArgumentException(
                        "Terrain surface page payload " + surfaceBytes
                                + " is outside the configured cap " + maxPageBytes);
            }
            boolean adopted = false;
            try {
                if (!surfaces.isEmpty() && bytes + surfaceBytes > maxPageBytes) {
                    flush();
                }
                surfaces.add(surface);
                adopted = true;
                bytes += surfaceBytes;
                if (bytes == maxPageBytes) {
                    flush();
                }
            } finally {
                if (!adopted) surface.disposeData();
            }
        }

        void flush() {
            if (surfaces.isEmpty()) return;
            RemixMesh mesh = null;
            try {
                mesh = new RemixMesh(surfaces.toArray(new RemixMeshSurface[0]));
                output.add(new MeshPage(category, mesh, band, cluster));
            } catch (RuntimeException | Error failure) {
                if (mesh != null) {
                    mesh.disposeData();
                    surfaces.clear();
                    bytes = 0;
                } else {
                    disposePending();
                }
                throw failure;
            }
            surfaces.clear();
            bytes = 0;
        }

        void disposePending() {
            for (RemixMeshSurface surface : surfaces) {
                surface.disposeData();
            }
            surfaces.clear();
            bytes = 0;
        }
    }

    private static final class SurfaceRef {
        private final SectionMeshData.Surface surface;
        private final int xOff;
        private final int yOff;
        private final int zOff;

        SurfaceRef(SectionMeshData.Surface surface, int xOff, int yOff, int zOff) {
            this.surface = surface;
            this.xOff = xOff;
            this.yOff = yOff;
            this.zOff = zOff;
        }

        SectionMeshData.Surface surface() {
            return surface;
        }

        int xOff() {
            return xOff;
        }

        int yOff() {
            return yOff;
        }

        int zOff() {
            return zOff;
        }
    }

    private static long configuredPageBytes() {
        long configured = Long.getLong("rtxremix.chunk.meshPageBytes", DEFAULT_MAX_PAGE_BYTES);
        return Math.max(MIN_CONFIGURED_PAGE_BYTES,
                Math.min(MAX_CONFIGURED_PAGE_BYTES, configured));
    }

    private static boolean categorySelected(int categoryMask, int category) {
        return (categoryMask & (1 << category)) != 0;
    }

    private static void validateCategoryMask(int categoryMask) {
        if ((categoryMask & ~ALL_CATEGORY_MASK) != 0) {
            throw new IllegalArgumentException(
                    "Invalid terrain category mask 0x" + Integer.toHexString(categoryMask));
        }
    }

    private void appendCanonicalPages(SurfaceBucket bucket,
                                      RemixMaterial material,
                                      PageAccumulator accumulator) {
        int totalQuads = bucket.totalVerts / VERTS_PER_QUAD;
        int maxQuadsPerSurface = (int) Math.max(1L,
                Math.min(Integer.MAX_VALUE, maxPageBytes / BYTES_PER_CANONICAL_QUAD));
        for (int firstQuad = 0; firstQuad < totalQuads; ) {
            int quadCount = Math.min(maxQuadsPerSurface, totalQuads - firstQuad);
            RemixMeshSurface surface = mergeCanonicalSurfaceRange(
                    bucket, material, firstQuad, quadCount);
            accumulator.add(surface, (long) quadCount * BYTES_PER_CANONICAL_QUAD);
            firstQuad += quadCount;
        }
    }

    private static RemixMeshSurface mergeCanonicalSurfaceRange(
            SurfaceBucket bucket,
            RemixMaterial material,
            int firstQuad,
            int quadCount) {
        int totalVerts = Math.multiplyExact(quadCount, VERTS_PER_QUAD);
        int totalIdx = Math.multiplyExact(quadCount, INDICES_PER_QUAD);
        ByteBuffer vm = null;
        ByteBuffer im = null;
        boolean transferred = false;

        try {
            vm = DirectBufferPool.acquire(Math.multiplyExact(totalVerts, STRIDE));
            im = DirectBufferPool.acquire(Math.multiplyExact(totalIdx, Integer.BYTES));

            int wantedStart = firstQuad;
            int wantedEnd = firstQuad + quadCount;
            int sourceStart = 0;
            int outputVerts = 0;
            for (int s = 0; s < bucket.count && sourceStart < wantedEnd; s++) {
                SurfaceRef ref = bucket.surfaces[s];
                SectionMeshData.Surface source = ref.surface();
                int sourceQuads = source.vertexCount() / VERTS_PER_QUAD;
                int sourceEnd = sourceStart + sourceQuads;
                int overlapStart = Math.max(wantedStart, sourceStart);
                int overlapEnd = Math.min(wantedEnd, sourceEnd);
                if (overlapStart < overlapEnd) {
                    int localFirstQuad = overlapStart - sourceStart;
                    int copyQuads = overlapEnd - overlapStart;
                    int copyVerts = copyQuads * VERTS_PER_QUAD;
                    int sourceByte = localFirstQuad * VERTS_PER_QUAD * STRIDE;
                    int copyBytes = copyVerts * STRIDE;

                    ByteBuffer src = source.vertexBuffer().duplicate().order(ByteOrder.LITTLE_ENDIAN);
                    src.position(sourceByte).limit(sourceByte + copyBytes);
                    vm.position(outputVerts * STRIDE);
                    vm.put(src);
                    addVertexOffset(vm, outputVerts, copyVerts,
                            ref.xOff(), ref.yOff(), ref.zOff());
                    outputVerts += copyVerts;
                }
                sourceStart = sourceEnd;
            }

            if (outputVerts != totalVerts) {
                throw new IllegalArgumentException(
                        "Canonical terrain page range exceeds the bucket payload");
            }
            putCanonicalQuadIndices(im, totalVerts);
            RemixMeshSurface surface = new RemixMeshSurface(material)
                    .setVertexData(vm, totalVerts)
                    .setIndexData(im, totalIdx)
                    .setFlags(MeshInfoSurfaceTriangles.TEXCOORD_BOUNDS);
            transferred = true;
            return surface;
        } finally {
            if (!transferred) {
                DirectBufferPool.release(vm);
                DirectBufferPool.release(im);
            }
        }
    }

    /**
     * Asserts the pipeline invariant that {@code DirectQuadWriter} emits: whole quads
     * whose indices follow the fixed per-quad pattern. Paging rewrites the indices from
     * that pattern rather than copying them, so a surface that breaks the invariant has
     * no representation here and must fail rather than be silently reinterpreted.
     */
    private static void requireCanonicalQuadIndices(SurfaceBucket bucket) {
        for (int s = 0; s < bucket.count; s++) {
            SectionMeshData.Surface surface = bucket.surfaces[s].surface();
            if (!surface.canonicalQuadIndices()
                    || surface.vertexCount() % VERTS_PER_QUAD != 0
                    || surface.indexCount() != canonicalIndexCount(surface.vertexCount())) {
                throw new IllegalArgumentException(
                        "Terrain surface in bucket " + bucket.key + " with "
                                + surface.vertexCount() + " vertices and "
                                + surface.indexCount()
                                + " indices does not carry canonical quad indices");
            }
        }
    }

    private static int findBucket(SurfaceBucket[] buckets, int bucketCount, int category,
                                  String key, int band, int cluster) {
        for (int i = 0; i < bucketCount; i++) {
            SurfaceBucket bucket = buckets[i];
            if (bucket.category == category && bucket.band == band && bucket.cluster == cluster
                    && Objects.equals(bucket.key, key)) {
                return i;
            }
        }
        return -1;
    }

    /** The bands the buckets cover, ascending, so pages come out in a stable order. */
    private static int[] distinctBands(SurfaceBucket[] buckets, int bucketCount) {
        int[] bands = new int[bucketCount];
        int count = 0;
        for (int i = 0; i < bucketCount; i++) {
            int band = buckets[i].band;
            boolean seen = false;
            for (int j = 0; j < count; j++) {
                if (bands[j] == band) {
                    seen = true;
                    break;
                }
            }
            if (!seen) bands[count++] = band;
        }
        int[] distinct = Arrays.copyOf(bands, count);
        Arrays.sort(distinct);
        return distinct;
    }

    private static void addVertexOffset(ByteBuffer vertices, int vertBase, int vertexCount,
                                        int xOff, int yOff, int zOff) {
        if (xOff == 0 && yOff == 0 && zOff == 0) return;
        int baseByte = vertBase * STRIDE;
        for (int v = 0; v < vertexCount; v++) {
            int pos = baseByte + v * STRIDE;
            vertices.putFloat(pos, vertices.getFloat(pos) + xOff);
            vertices.putFloat(pos + 4, vertices.getFloat(pos + 4) + yOff);
            vertices.putFloat(pos + 8, vertices.getFloat(pos + 8) + zOff);
        }
    }

    private static int canonicalIndexCount(int vertexCount) {
        return (vertexCount / VERTS_PER_QUAD) * INDICES_PER_QUAD;
    }

    /**
     * Writes the fixed per-quad index pattern for a whole page. Every page starts its own
     * vertex numbering at zero, so the pattern is position-independent and comes from the
     * shared cache rather than being generated per page.
     */
    static void putCanonicalQuadIndices(ByteBuffer dst, int vertexCount) {
        int indexCount = canonicalIndexCount(vertexCount);
        ByteBuffer indexBytes = dst.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        indexBytes.position(0);
        IntBuffer ints = indexBytes.slice().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        ints.put(canonicalIndices(indexCount), 0, indexCount);
    }

    private static int[] canonicalIndices(int indexCount) {
        int[] cached = canonicalIndexCache;
        if (cached.length >= indexCount && canonicalIndexCacheFilled >= indexCount) {
            return cached;
        }

        synchronized (BlockMeshBuilder.class) {
            cached = canonicalIndexCache;
            int filled = canonicalIndexCacheFilled;
            if (cached.length < indexCount) {
                int newLength = Math.max(indexCount, Math.max(INDICES_PER_QUAD, cached.length * 2));
                cached = Arrays.copyOf(cached, newLength);
            }
            fillCanonicalIndices(cached, filled, indexCount);
            canonicalIndexCache = cached;
            canonicalIndexCacheFilled = indexCount;
            return cached;
        }
    }

    private static void fillCanonicalIndices(int[] dst, int fromIndex, int toIndex) {
        int startQuad = fromIndex / INDICES_PER_QUAD;
        int endQuad = toIndex / INDICES_PER_QUAD;
        for (int q = startQuad; q < endQuad; q++) {
            int base = q * VERTS_PER_QUAD;
            int i = q * INDICES_PER_QUAD;
            dst[i] = base;
            dst[i + 1] = base + 2;
            dst[i + 2] = base + 1;
            dst[i + 3] = base;
            dst[i + 4] = base + 3;
            dst[i + 5] = base + 2;
        }
    }
}
