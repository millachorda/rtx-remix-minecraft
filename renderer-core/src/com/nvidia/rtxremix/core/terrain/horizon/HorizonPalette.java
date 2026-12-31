/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An append-only id assignment for names, block states or biomes, shared by
 * every tile of one cache directory. Ids are dense from 0 and fit a short;
 * names are whatever the version layer serializes (for a block state, its
 * {@code BlockStateParser} form), so ids survive restarts and registry
 * changes, and a name the game no longer knows resolves to a fallback rather
 * than to a different block. Thread safe.
 */
public final class HorizonPalette {
    /** Most entries a palette holds; past it {@link #id} returns {@link #OVERFLOW}. */
    public static final int MAX_ENTRIES = Short.MAX_VALUE;
    public static final int OVERFLOW = 0;

    private final Map<String, Integer> ids = new HashMap<>();
    private final List<String> names = new ArrayList<>();
    private int savedCount;

    /** The id for {@code name}, assigning the next one if it is new. */
    public synchronized int id(String name) {
        Integer id = ids.get(name);
        if (id != null) return id;
        if (names.size() >= MAX_ENTRIES) return OVERFLOW;
        int next = names.size();
        names.add(name);
        ids.put(name, next);
        return next;
    }

    /** The name for an id, or null if it was never assigned. */
    public synchronized String name(int id) {
        return id >= 0 && id < names.size() ? names.get(id) : null;
    }

    public synchronized int size() {
        return names.size();
    }

    /** Names added since the last {@link #markSaved}, in id order. */
    public synchronized List<String> unsaved() {
        return new ArrayList<>(names.subList(savedCount, names.size()));
    }

    public synchronized List<String> all() {
        return new ArrayList<>(names);
    }

    public synchronized void markSaved() {
        savedCount = names.size();
    }

    /** Restores names read back from disk, in id order, as already saved. */
    public synchronized void load(List<String> loaded) {
        ids.clear();
        names.clear();
        for (String name : loaded) {
            ids.putIfAbsent(name, names.size());
            names.add(name);
        }
        savedCount = names.size();
    }
}
