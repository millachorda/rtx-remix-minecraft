/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

/** The OpenAL calls the acoustics need, so that tests can run them against a fake. */
interface Efx {
    /** Whether the current device has EFX and at least one auxiliary send. */
    boolean supported();

    int createSlot();

    int createReverb();

    int createFilter();

    void deleteSlot(int slot);

    void deleteReverb(int reverb);

    void deleteFilter(int filter);

    /** Writes the reverb and loads it in the slot; a slot keeps a copy, so both are needed. */
    void applyReverb(int slot, int reverb, ReverbParams params, double echo);

    /** Attaches filters to a source; a source keeps copies, so one filter object serves them all. */
    void applySource(int source, int slot, int filter, SourceParams params);

    /** The pending OpenAL error, cleared by reading it; 0 for none. */
    int error();
}
