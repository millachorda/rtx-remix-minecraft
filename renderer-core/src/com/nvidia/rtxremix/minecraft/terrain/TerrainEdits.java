/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import java.util.HashMap;
import java.util.Map;

/**
 * How far each loaded column's shown mesh is behind its captured changes, so that a moving block can stay in the
 * scene until the terrain that takes its place is there. Render thread only.
 */
public final class TerrainEdits {
    private static final class Column {
        long captured;
        long published;
    }

    private static final Map<Long, Column> COLUMNS = new HashMap<>();

    private TerrainEdits() {
    }

    /** The number of the last change captured in a column; 0 when none was. */
    public static long captured(int cx, int cz) {
        Column column = COLUMNS.get(key(cx, cz));
        return column == null ? 0L : column.captured;
    }

    /** The number of the last change the column's shown mesh includes. */
    public static long published(int cx, int cz) {
        Column column = COLUMNS.get(key(cx, cz));
        return column == null ? 0L : column.published;
    }

    static void captured(int cx, int cz, long edit) {
        COLUMNS.computeIfAbsent(key(cx, cz), unused -> new Column()).captured = edit;
    }

    static void published(int cx, int cz, long edit) {
        COLUMNS.computeIfAbsent(key(cx, cz), unused -> new Column()).published = edit;
    }

    static void forget(int cx, int cz) {
        COLUMNS.remove(key(cx, cz));
    }

    /** Forgets every column, as when the world changes: a new column counts its edits from zero. */
    static void clear() {
        COLUMNS.clear();
    }

    private static long key(int cx, int cz) {
        return (long) cx << 32 | cz & 0xFFFFFFFFL;
    }
}
