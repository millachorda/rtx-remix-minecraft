/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/** The reverb of the room around the listener, in EFX units. */
record ReverbParams(double level, double gainHf, double decay, double decayHfRatio,
        double reflectionsDelay, double lateDelay) {
    static final ReverbParams DRY = new ReverbParams(0.0, 0.89, 0.1, 0.83, 0.0, 0.0);

    ReverbParams towards(ReverbParams target, double share) {
        return new ReverbParams(
                level + (target.level - level) * share,
                gainHf + (target.gainHf - gainHf) * share,
                decay + (target.decay - decay) * share,
                decayHfRatio + (target.decayHfRatio - decayHfRatio) * share,
                reflectionsDelay + (target.reflectionsDelay - reflectionsDelay) * share,
                lateDelay + (target.lateDelay - lateDelay) * share);
    }

    /** Whether the difference is too small to hear, and so not worth an OpenAL update. */
    boolean near(ReverbParams other) {
        return Math.abs(level - other.level) <= 0.01
                && Math.abs(gainHf - other.gainHf) <= 0.02
                && Math.abs(decay - other.decay) <= 0.03 * Math.max(decay, other.decay)
                && Math.abs(decayHfRatio - other.decayHfRatio) <= 0.02
                && Math.abs(reflectionsDelay - other.reflectionsDelay) <= 0.002
                && Math.abs(lateDelay - other.lateDelay) <= 0.002;
    }
}
