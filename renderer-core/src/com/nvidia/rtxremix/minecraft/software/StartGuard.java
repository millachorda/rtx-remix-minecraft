/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Notices a game that died while software ray tracing was starting. A file exists from just before
 * the first GL object until enough frames were drawn; finding it at launch means the last start
 * never got that far, a driver crash perhaps, and this launch must not try the same thing again.
 */
final class StartGuard {
    /** Frames after which a start counts as good: a few seconds, well past every first use. */
    static final int GOOD_FRAMES = 200;

    private final Path file;
    private boolean pending;
    private int frames;

    StartGuard(Path file) {
        this.file = file;
    }

    /** Whether the last start died. Asking clears the mark, so only one launch is held back. */
    boolean takeFailure() {
        try {
            return Files.deleteIfExists(file);
        } catch (IOException e) {
            return false;
        }
    }

    void starting() {
        frames = 0;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "Software ray tracing is starting. Safe to delete.");
            pending = true;
        } catch (IOException e) {
            // Without the mark a crash is only not noticed next time.
            pending = false;
        }
    }

    void frameDrawn() {
        if (pending && ++frames >= GOOD_FRAMES) {
            settled();
        }
    }

    /** The start is over, well or by a failure that was handled. */
    void settled() {
        if (pending) {
            pending = false;
            takeFailure();
        }
    }
}
