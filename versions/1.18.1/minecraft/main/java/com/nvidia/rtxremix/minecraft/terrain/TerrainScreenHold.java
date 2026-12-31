/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

/** Implemented by the terrain loading screen, which may outlast vanilla's request to close it. */
public interface TerrainScreenHold {
    /** Asks whether to stay open; when true, the screen closes itself once the hold ends. */
    boolean rtxremix$holdClose();
}
