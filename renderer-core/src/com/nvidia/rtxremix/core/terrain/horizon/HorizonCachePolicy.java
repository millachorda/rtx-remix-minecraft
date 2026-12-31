/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

/**
 * When a cached column must be read again from its source.
 *
 * <p>Stamps are epoch milliseconds. A column read from the world's saved
 * chunks carries the modification time its region file had then; a column
 * sampled from a loaded client chunk carries the time it was sampled, which is
 * as new as anything saved before it. The source reports its current stamp
 * for the column: the region file's modification time, or {@link #UNKNOWN}
 * when there is no readable source, as in multiplayer, where whatever was
 * last seen stays.
 */
public final class HorizonCachePolicy {
    public static final long UNKNOWN = 0L;

    private HorizonCachePolicy() {
    }

    /** Whether a cached column is older than its source. */
    public static boolean isStale(long cachedStamp, long sourceStamp) {
        return sourceStamp != UNKNOWN && sourceStamp > cachedStamp;
    }
}
