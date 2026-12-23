/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decides which side releases a section compile task's region snapshot. A task is either
 * run by a worker, which then owns the region until {@code doTask} returns, or dropped
 * unrun (cancelled, cleared from the queue, or discarded on dispose), in which case the
 * canceller releases it. Exactly one of {@link #tryBeginRun()} and {@link #tryClaimUnrun()}
 * ever succeeds, so the region is never released while a worker may still read it and is
 * never left to the collector when the task is dropped.
 */
public final class CompileTaskRegionClaim {
    static final int NEW = 0;
    static final int RUNNING = 1;
    static final int RELEASED = 2;

    private final AtomicInteger state = new AtomicInteger(NEW);

    /**
     * Called at the start of {@code doTask}. Returns false when the task was already
     * dropped and its region released; the caller must then not read the region.
     * A second run of the same task (never done by vanilla) is allowed to proceed.
     */
    public boolean tryBeginRun() {
        return state.compareAndSet(NEW, RUNNING) || state.get() == RUNNING;
    }

    /** Called on cancel. Returns true when the caller now owns the region and must release it. */
    public boolean tryClaimUnrun() {
        return state.compareAndSet(NEW, RELEASED);
    }

    int state() {
        return state.get();
    }
}
