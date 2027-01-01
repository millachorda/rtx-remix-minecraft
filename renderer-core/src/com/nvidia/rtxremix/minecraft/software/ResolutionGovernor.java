/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.util.Arrays;

/**
 * Picks the lighting resolution, and drops bounced light last. It starts at the cheapest level and
 * climbs while there is room: under a GPU budget where the driver measures GPU time, otherwise,
 * on macOS for one, by the time between frames.
 */
final class ResolutionGovernor {
    static final float[] SCALES = {0.25f, 0.25f, 0.35f, 0.5f, 0.7f, 1.0f};
    private static final int WINDOW = 24;
    /** Frames to look at before the first climb, and after a climb that did not hold. */
    private static final int FIRST_DELAY = 60;
    private static final int RETRY_DELAY = 480;
    /** Between frames: climb while faster than the first, step down when slower than the second. */
    private static final double SMOOTH_MS = 17.5;
    private static final double SLOW_MS = 24;
    /** Slower than this at the cheapest level for this long is worth telling the player. */
    private static final double UNUSABLE_MS = 50;
    private static final double UNUSABLE_FOR_MS = 10_000;

    private final double budgetMs;
    private final boolean measuresGpu;
    private final double[] samples = new double[WINDOW];
    private int count;
    private int level;
    private int sinceChange;
    private int raiseDelay = FIRST_DELAY;
    private double slowFor;
    private boolean slowTold;

    /** @param measuresGpu whether {@link #sample} gets GPU time instead of time between frames */
    ResolutionGovernor(double budgetMs, boolean measuresGpu) {
        this.budgetMs = budgetMs;
        this.measuresGpu = measuresGpu;
    }

    float scale() {
        return SCALES[level];
    }

    boolean bounce() {
        return level > 0;
    }

    int level() {
        return level;
    }

    /**
     * Takes one frame's GPU time, or the time since the last frame.
     *
     * @return whether the level changed
     */
    boolean sample(double milliseconds) {
        samples[count++ % WINDOW] = milliseconds;
        sinceChange++;
        if (count < WINDOW) {
            return false;
        }
        double[] sorted = samples.clone();
        Arrays.sort(sorted);
        double median = sorted[WINDOW / 2];
        if (median > (measuresGpu ? budgetMs : SLOW_MS) && level > 0) {
            // Not tried again soon, so the picture does not pulse.
            raiseDelay = Math.min(Math.max(raiseDelay * 2, RETRY_DELAY), 14400);
            return change(level - 1);
        }
        boolean room = measuresGpu ? median * cost(level + 1) < budgetMs * 0.8 : median < SMOOTH_MS;
        return room && level < SCALES.length - 1 && sinceChange >= raiseDelay && change(level + 1);
    }

    /**
     * Takes the time since the last frame.
     *
     * @return true once, when even the cheapest level has been unusably slow for a while
     */
    boolean becameUnusable(double milliseconds) {
        slowFor = level == 0 && milliseconds > UNUSABLE_MS ? slowFor + milliseconds : Math.max(0, slowFor - 4 * milliseconds);
        if (slowTold || slowFor < UNUSABLE_FOR_MS) {
            return false;
        }
        slowTold = true;
        return true;
    }

    /** How much more the next level is expected to cost. */
    private static double cost(int next) {
        if (next >= SCALES.length) {
            return 1;
        }
        double ratio = SCALES[next] / SCALES[next - 1];
        return next == 1 ? 2.5 : ratio * ratio;
    }

    private boolean change(int next) {
        level = next;
        count = 0;
        sinceChange = 0;
        return true;
    }
}
