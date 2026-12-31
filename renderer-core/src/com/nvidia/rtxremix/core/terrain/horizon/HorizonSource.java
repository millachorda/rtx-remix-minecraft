/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import java.nio.file.Path;

/**
 * What the version layer supplies to the extended horizon for one world and
 * dimension. One instance stands for one such pair; a new instance means a new
 * cache.
 */
public interface HorizonSource {
    /** Directory of this world's and dimension's cache, or null to keep nothing on disk. */
    Path cacheDirectory();

    /** Whether saved chunks can be read, that is, whether this is the integrated server's world. */
    boolean canReadStorage();

    /**
     * The current stamp of a column's saved data, {@link HorizonCachePolicy#UNKNOWN}
     * when there is none. Called on the horizon loader thread; must be cheap.
     */
    long storageStamp(int cx, int cz);

    /**
     * Reads a column's surface from saved chunk data, read-only and never
     * generating anything; null when the chunk was never saved or is not
     * complete enough to show. Called on the horizon loader thread, which may
     * block here; must never block the server thread.
     */
    HorizonColumn readStorage(int cx, int cz, HorizonPalette states, HorizonPalette biomes)
            throws Exception;

    /**
     * Samples a column the client has loaded, or returns null if it is not
     * loaded. Render thread only.
     */
    HorizonColumn sampleLoaded(int cx, int cz, HorizonPalette states, HorizonPalette biomes);

    /**
     * How a block state, by palette name, looks on top in a biome. Never null:
     * a name the game no longer knows, or a block with no top face, gets a
     * fallback. Called on the horizon mesh thread.
     */
    HorizonLook look(String stateName, String biomeName);

    /**
     * How a block state looks from the side in a biome, for the skirts of a
     * cell it tops or lies under: a grass block's side face rather than its
     * top. Never null; by default the top look. Called on the horizon mesh
     * thread.
     */
    default HorizonLook sideLook(String stateName, String biomeName) {
        return look(stateName, biomeName);
    }
}
