/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

import java.util.Arrays;

/**
 * Reusable quad list written by {@link FarSurfaceMesher}.
 *
 * <p>Vertices are interleaved {@code x, y, z, u, v} floats, four per quad,
 * in column-local coordinates: {@code x} and {@code z} in {@code [0, 16]},
 * {@code y} in world blocks. Each quad winds counter-clockwise seen from the
 * side its {@link FarFace} normal points to, so it triangulates as
 * {@code (0, 1, 2), (0, 2, 3)}. UVs are in block units for a repeating
 * texture: top faces use {@code (x, z)}; side faces use the horizontal
 * coordinate that runs left to right when seen from outside and {@code -y},
 * so adjacent skirts tile continuously and textures stay upright.</p>
 *
 * <p>Storage grows by doubling and is never shrunk, so a buffer reused across
 * builds stops allocating once it has seen its largest column. A column emits
 * at most {@link #MAX_QUADS_PER_COLUMN} quads, so constructing with that
 * capacity avoids growth altogether. Not thread-safe.</p>
 */
public final class FarSurfaceQuads {
    public static final int FLOATS_PER_VERTEX = 5;
    public static final int VERTICES_PER_QUAD = 4;
    public static final int FLOATS_PER_QUAD = FLOATS_PER_VERTEX * VERTICES_PER_QUAD;

    /**
     * One top quad and four two-part skirts per cell at full resolution is the
     * worst case.
     */
    public static final int MAX_QUADS_PER_COLUMN = FarSurfaceInput.CELLS * (1 + 2 * (FarFace.COUNT - 1));

    private static final int DEFAULT_CAPACITY = 64;

    private float[] vertices;
    private byte[] faces;
    private int[] materials;
    private int quadCount;

    public FarSurfaceQuads() {
        this(DEFAULT_CAPACITY);
    }

    public FarSurfaceQuads(int initialQuadCapacity) {
        int capacity = Math.max(1, initialQuadCapacity);
        vertices = new float[capacity * FLOATS_PER_QUAD];
        faces = new byte[capacity];
        materials = new int[capacity];
    }

    public void clear() {
        quadCount = 0;
    }

    public int quadCount() {
        return quadCount;
    }

    public int vertexCount() {
        return quadCount * VERTICES_PER_QUAD;
    }

    /** Number of quads the current storage holds before it has to grow. */
    public int capacity() {
        return faces.length;
    }

    public void ensureCapacity(int quads) {
        if (quads <= faces.length) {
            return;
        }
        int capacity = faces.length;
        while (capacity < quads) {
            capacity *= 2;
        }
        vertices = Arrays.copyOf(vertices, capacity * FLOATS_PER_QUAD);
        faces = Arrays.copyOf(faces, capacity);
        materials = Arrays.copyOf(materials, capacity);
    }

    /**
     * Live interleaved vertex storage; only the first
     * {@code quadCount() * FLOATS_PER_QUAD} floats are valid, and the array
     * may be replaced by a later build that grows the buffer.
     */
    public float[] vertices() {
        return vertices;
    }

    public int face(int quad) {
        return faces[quad];
    }

    public int material(int quad) {
        return materials[quad];
    }

    public float x(int quad, int vertex) {
        return vertices[offset(quad, vertex)];
    }

    public float y(int quad, int vertex) {
        return vertices[offset(quad, vertex) + 1];
    }

    public float z(int quad, int vertex) {
        return vertices[offset(quad, vertex) + 2];
    }

    public float u(int quad, int vertex) {
        return vertices[offset(quad, vertex) + 3];
    }

    public float v(int quad, int vertex) {
        return vertices[offset(quad, vertex) + 4];
    }

    private static int offset(int quad, int vertex) {
        return quad * FLOATS_PER_QUAD + vertex * FLOATS_PER_VERTEX;
    }

    /** Appends an up-facing quad covering {@code [x0, x1] x [z0, z1]} at height {@code y}. */
    void addTop(int x0, int z0, int x1, int z1, int y, int material) {
        int base = begin(FarFace.UP, material);
        base = put(base, x0, y, z0, x0, z0);
        base = put(base, x0, y, z1, x0, z1);
        base = put(base, x1, y, z1, x1, z1);
        put(base, x1, y, z0, x1, z0);
    }

    /**
     * Appends a vertical quad facing {@code face} on the plane {@code plane}
     * (an {@code x} for west/east, a {@code z} for north/south), spanning
     * {@code [a0, a1]} along the other horizontal axis and
     * {@code [bottom, top]} vertically.
     */
    void addSide(int face, int plane, int a0, int a1, int bottom, int top, int material) {
        int base = begin(face, material);
        switch (face) {
            case FarFace.EAST -> {
                base = put(base, plane, bottom, a0, -a0, -bottom);
                base = put(base, plane, top, a0, -a0, -top);
                base = put(base, plane, top, a1, -a1, -top);
                put(base, plane, bottom, a1, -a1, -bottom);
            }
            case FarFace.WEST -> {
                base = put(base, plane, bottom, a0, a0, -bottom);
                base = put(base, plane, bottom, a1, a1, -bottom);
                base = put(base, plane, top, a1, a1, -top);
                put(base, plane, top, a0, a0, -top);
            }
            case FarFace.SOUTH -> {
                base = put(base, a0, bottom, plane, a0, -bottom);
                base = put(base, a1, bottom, plane, a1, -bottom);
                base = put(base, a1, top, plane, a1, -top);
                put(base, a0, top, plane, a0, -top);
            }
            case FarFace.NORTH -> {
                base = put(base, a0, bottom, plane, -a0, -bottom);
                base = put(base, a0, top, plane, -a0, -top);
                base = put(base, a1, top, plane, -a1, -top);
                put(base, a1, bottom, plane, -a1, -bottom);
            }
            default -> throw new IllegalArgumentException("not a side face: " + face);
        }
    }

    private int begin(int face, int material) {
        ensureCapacity(quadCount + 1);
        int quad = quadCount++;
        faces[quad] = (byte) face;
        materials[quad] = material;
        return quad * FLOATS_PER_QUAD;
    }

    private int put(int base, float x, float y, float z, float u, float v) {
        float[] out = vertices;
        out[base] = x;
        out[base + 1] = y;
        out[base + 2] = z;
        out[base + 3] = u;
        out[base + 4] = v;
        return base + FLOATS_PER_VERTEX;
    }
}
