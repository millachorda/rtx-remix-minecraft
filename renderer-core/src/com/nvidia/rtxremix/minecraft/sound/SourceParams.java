/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/**
 * What one source plays through: the direct low-pass filter and the filter on its reverb send.
 * The high-frequency gains are relative to the plain ones, as in EFX.
 */
record SourceParams(double gain, double gainHf, double send, double sendHf) {
    static final SourceParams NEUTRAL = new SourceParams(1.0, 1.0, 0.0, 1.0);

    SourceParams towards(SourceParams target, double share) {
        return new SourceParams(
                gain + (target.gain - gain) * share,
                gainHf + (target.gainHf - gainHf) * share,
                send + (target.send - send) * share,
                sendHf + (target.sendHf - sendHf) * share);
    }

    boolean near(SourceParams other, double tolerance) {
        return Math.abs(gain - other.gain) <= tolerance
                && Math.abs(gainHf - other.gainHf) <= tolerance
                && Math.abs(send - other.send) <= tolerance
                && Math.abs(sendHf - other.sendHf) <= tolerance;
    }
}
