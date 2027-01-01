/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

/** Lets tests outside this package play the terrain's side of {@link TerrainEdits}. */
public final class TerrainEditsAccess {
    private TerrainEditsAccess() {
    }

    public static void captured(int cx, int cz, long edit) {
        TerrainEdits.captured(cx, cz, edit);
    }

    public static void published(int cx, int cz, long edit) {
        TerrainEdits.published(cx, cz, edit);
    }

    public static void forget(int cx, int cz) {
        TerrainEdits.forget(cx, cz);
    }
}
