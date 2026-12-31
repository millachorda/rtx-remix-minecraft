/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * What the local client is still owed; server thread only. Its own class because Mixin refuses to load
 * a helper from inside a mixin package, which closed the game as soon as a world was entered.
 */
public final class PlayerChunkBacklog {
    public final LongSet pending = new LongOpenHashSet();
    public final PacedUnloadQueue unloads = new PacedUnloadQueue();
}
