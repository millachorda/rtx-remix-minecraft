/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What the tracer knows about each kind of block: shape, atlas sprite per face, tint and light.
 * Equal descriptions share one id. Filled by the encoding thread, read by the render thread.
 */
public final class MaterialTable {
    /** Floats per material: eight RGBA texels. */
    public static final int STRIDE = 32;
    /** Used once the table is full, so a huge modpack loses variety and not blocks. */
    static final int FALLBACK = 1;

    static final int FLAG_WATERLOGGED = 1 << 6;
    static final int FLAG_AREA_LIGHT = 1 << 7;
    static final int FLAG_GLASS = 1 << 8;

    /**
     * One material.
     *
     * <p>Faces are ordered -x, +x, -y, +y, -z, +z. {@code box} is min xyz and max xyz in blocks,
     * and is only read for {@link Voxels#BOX}; bit {@code x + 2y + 4z} of {@code octants} marks a
     * filled half-block. {@code areaLight} marks a source that comes in large sheets, lava, which
     * lights the scene when a bounced ray finds it instead of through the light list. {@code glass}
     * marks a block that colours the light passing through it.
     */
    public static final class Description {
        public int kind = Voxels.CUBE;
        public final float[] sprites = new float[24];
        public int tint = 0xFFFFFF;
        public int tintedFaces;
        public int emission;
        public int lightColor = 0xFFFFFF;
        public boolean areaLight;
        public boolean waterlogged;
        public boolean glass;
        public final float[] box = {0, 0, 0, 1, 1, 1};
        public int octants;

        public void sprite(int face, float u0, float v0, float u1, float v1) {
            sprites[face * 4] = u0;
            sprites[face * 4 + 1] = v0;
            sprites[face * 4 + 2] = u1;
            sprites[face * 4 + 3] = v1;
        }
    }


    private float[] data = new float[STRIDE * 64];
    private final byte[] kinds = new byte[Voxels.MAX_MATERIALS];
    private final Map<Integer, int[]> byHash = new HashMap<>();
    private final Map<Object, Integer> byBlock = new IdentityHashMap<>();
    private int size;
    private int uploaded;

    public MaterialTable() {
        clear();
    }

    /** Forgets everything, for a resource reload. */
    public synchronized void clear() {
        byHash.clear();
        byBlock.clear();
        size = 1;
        uploaded = 0;
        Description grey = new Description();
        add(grey);
    }

    /** The id of a game's block, described only the first time; the description may be null for air. */
    public synchronized int of(Object block, Supplier<Description> describe) {
        Integer known = byBlock.get(block);
        if (known == null) {
            Description description = describe.get();
            known = description == null ? 0 : add(description);
            byBlock.put(block, known);
        }
        return known;
    }

    /** The id of a description, 1 to 8191. */
    public synchronized int add(Description d) {
        float[] packed = pack(d);
        int hash = 31 * Arrays.hashCode(packed) + d.kind;
        int[] same = byHash.getOrDefault(hash, new int[0]);
        for (int id : same) {
            if (kinds[id] == d.kind
                    && Arrays.equals(data, id * STRIDE, (id + 1) * STRIDE, packed, 0, STRIDE)) {
                return id;
            }
        }
        if (size == Voxels.MAX_MATERIALS) {
            return FALLBACK;
        }
        int id = size++;
        if (size * STRIDE > data.length) {
            data = Arrays.copyOf(data, data.length * 2);
        }
        System.arraycopy(packed, 0, data, id * STRIDE, STRIDE);
        kinds[id] = (byte) d.kind;
        same = Arrays.copyOf(same, same.length + 1);
        same[same.length - 1] = id;
        byHash.put(hash, same);
        return id;
    }

    public synchronized int size() {
        return size;
    }

    public int kind(int id) {
        return kinds[id];
    }

    /** Whether the material belongs in the light list. */
    public synchronized boolean isLight(int id) {
        return data[id * STRIDE + 28] > 0 && ((int) data[id * STRIDE + 27] & FLAG_AREA_LIGHT) == 0;
    }

    /** Light level over 15. */
    synchronized float emission(int id) {
        return data[id * STRIDE + 28];
    }

    synchronized int lightColor(int id) {
        return (int) data[id * STRIDE + 29];
    }

    /** The rows added since the last call, as {first id, floats...}, or null when there are none. */
    synchronized Pending takePending() {
        if (uploaded == size) {
            return null;
        }
        Pending pending = new Pending(uploaded, Arrays.copyOfRange(data, uploaded * STRIDE, size * STRIDE));
        uploaded = size;
        return pending;
    }

    record Pending(int firstId, float[] rows) {
    }

    private static float[] pack(Description d) {
        float[] out = new float[STRIDE];
        System.arraycopy(d.sprites, 0, out, 0, 24);
        out[24] = (d.tint >> 16 & 255) / 255f;
        out[25] = (d.tint >> 8 & 255) / 255f;
        out[26] = (d.tint & 255) / 255f;
        out[27] = d.tintedFaces & 63 | (d.waterlogged ? FLAG_WATERLOGGED : 0) | (d.areaLight ? FLAG_AREA_LIGHT : 0)
                | (d.glass ? FLAG_GLASS : 0);
        out[28] = Math.max(0, Math.min(15, d.emission)) / 15f;
        out[29] = d.lightColor & 0xFFFFFF;
        out[30] = d.kind == Voxels.OCTANTS ? d.octants & 255 : corner(d.box, 0);
        out[31] = corner(d.box, 3);
        return out;
    }

    /** Three coordinates in sixteenths of a block, five bits each. */
    private static int corner(float[] box, int at) {
        int packed = 0;
        for (int axis = 0; axis < 3; axis++) {
            packed |= Math.max(0, Math.min(16, Math.round(box[at + axis] * 16))) << axis * 5;
        }
        return packed;
    }

    /** How a version draws a block's faces. */
    public enum Layer {
        OPAQUE,
        CUTOUT,
        TRANSLUCENT
    }

    /**
     * Decides how rays meet a block.
     *
     * @param boxes the block's collision boxes, min xyz and max xyz each; none for plants
     * @param drawn whether the block has a visible model
     * @param pane whether it is a thin pane or bars, whose box would shade far more than they do
     */
    public static void classify(
            Description d, double[] boxes, boolean drawn, Layer layer, boolean pane, boolean water, boolean lava) {
        if (lava) {
            d.kind = Voxels.CUBE;
            d.areaLight = true;
            return;
        }
        d.glass = drawn && !water && layer == Layer.TRANSLUCENT;
        shape(d, drawn && !pane && layer != Layer.TRANSLUCENT ? boxes : new double[0]);
        if (d.kind == Voxels.OCTANTS && d.octants == 255) {
            d.kind = layer == Layer.CUTOUT ? Voxels.CUTOUT : Voxels.CUBE;
        }
        if (water) {
            d.waterlogged = true;
            if (d.kind == Voxels.OPEN) {
                d.kind = Voxels.WATER;
            }
        }
    }

    /**
     * Describes a partial block's shape from its boxes: octants when they fill half-blocks exactly,
     * otherwise their bounding box, or {@link Voxels#OPEN} when there is hardly anything there.
     *
     * @param boxes min xyz, max xyz per box
     */
    public static void shape(Description d, double[] boxes) {
        double[] min = {1, 1, 1};
        double[] max = {0, 0, 0};
        int octants = 0;
        boolean exact = boxes.length > 0;
        for (int b = 0; b < boxes.length; b += 6) {
            for (int axis = 0; axis < 3; axis++) {
                double lo = Math.max(0, boxes[b + axis]);
                double hi = Math.min(1, boxes[b + axis + 3]);
                min[axis] = Math.min(min[axis], lo);
                max[axis] = Math.max(max[axis], hi);
                exact &= Math.abs(lo * 2 - Math.rint(lo * 2)) < 1e-6 && Math.abs(hi * 2 - Math.rint(hi * 2)) < 1e-6;
            }
            for (int o = 0; o < 8; o++) {
                boolean inside = true;
                for (int axis = 0; axis < 3; axis++) {
                    double center = (o >> axis & 1) * 0.5 + 0.25;
                    inside &= center > boxes[b + axis] && center < boxes[b + axis + 3];
                }
                octants |= inside ? 1 << o : 0;
            }
        }
        double volume = Math.max(0, max[0] - min[0]) * Math.max(0, max[1] - min[1]) * Math.max(0, max[2] - min[2]);
        if (volume < 0.02) {
            d.kind = Voxels.OPEN;
        } else if (exact && octants != 0) {
            d.kind = Voxels.OCTANTS;
            d.octants = octants;
        } else {
            d.kind = Voxels.BOX;
            for (int axis = 0; axis < 3; axis++) {
                d.box[axis] = (float) min[axis];
                d.box[axis + 3] = (float) max[axis];
            }
        }
    }

    /** A light colour from a block's registry path, warm unless the name says otherwise. */
    public static int lightColorOf(String path) {
        if (path.contains("soul")) {
            return 0x54C8FF;
        }
        if (path.contains("redstone")) {
            return 0xFF3820;
        }
        if (path.contains("copper_torch") || path.contains("copper_lantern")) {
            return 0x8CFF9A;
        }
        if (path.contains("portal") || path.contains("amethyst") || path.contains("respawn_anchor")
                || path.contains("crying_obsidian")) {
            return 0xB070FF;
        }
        if (path.contains("sea_lantern") || path.contains("beacon") || path.contains("conduit")
                || path.contains("sea_pickle") || path.contains("sculk")) {
            return 0xB4E6FF;
        }
        if (path.contains("end_rod") || path.contains("pearlescent")) {
            return 0xFFF2E6;
        }
        if (path.contains("verdant") || path.contains("glow_lichen")) {
            return 0xC8FFB0;
        }
        return 0xFFC894;
    }
}
