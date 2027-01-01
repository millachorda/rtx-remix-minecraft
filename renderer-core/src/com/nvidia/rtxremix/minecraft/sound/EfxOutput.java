/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owns the OpenAL objects for one opened device: a reverb in an effect slot and a filter.
 * They are created on the sound thread by the first sound that needs them, and released when
 * Minecraft closes the device. The lock covers a crash shutdown, which may close it elsewhere.
 */
final class EfxOutput {
    private static final Logger LOGGER = LoggerFactory.getLogger(EfxOutput.class);
    /** Stray errors can follow a source that has just ended; a device that keeps failing is given up. */
    private static final int MAX_ERRORS = 50;

    private final Efx efx;
    private boolean opened;
    private int slot;
    private int reverb;
    private int filter;
    private boolean released;
    private volatile boolean failed;
    volatile int errors;
    volatile int lastError;

    EfxOutput(Efx efx) {
        this.efx = efx;
    }

    boolean failed() {
        return failed;
    }

    synchronized void applySource(int source, SourceParams params) {
        if (open()) {
            efx.applySource(source, slot, filter, params);
            check();
        }
    }

    synchronized void applyReverb(ReverbParams params, double echo) {
        if (open()) {
            efx.applyReverb(slot, reverb, params, echo);
            check();
        }
    }

    private boolean open() {
        if (released || failed) {
            return false;
        }
        if (!opened) {
            if (!efx.supported()) {
                fail("this sound device has no EFX effects");
                return false;
            }
            efx.error();
            slot = efx.createSlot();
            reverb = efx.createReverb();
            filter = efx.createFilter();
            opened = true;
            int error = efx.error();
            if (error != 0) {
                fail("OpenAL error " + error + " while creating the effects");
                return false;
            }
        }
        return true;
    }

    private void check() {
        int error = efx.error();
        if (error != 0) {
            lastError = error;
            if (++errors >= MAX_ERRORS) {
                fail("OpenAL keeps reporting error " + error);
            }
        }
    }

    private void fail(String why) {
        failed = true;
        LOGGER.info("Realistic sound is off: {}", why);
    }

    /** Must run after Minecraft deleted its sources: a slot in use cannot be deleted. */
    synchronized void release() {
        if (released) {
            return;
        }
        released = true;
        if (opened) {
            efx.deleteSlot(slot);
            efx.deleteReverb(reverb);
            efx.deleteFilter(filter);
            int error = efx.error();
            if (error != 0) {
                lastError = error;
                errors++;
                LOGGER.warn("OpenAL error {} while releasing the sound effects", error);
            }
        }
    }
}
