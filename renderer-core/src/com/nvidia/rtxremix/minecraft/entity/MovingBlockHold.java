/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.nvidia.rtxremix.minecraft.terrain.TerrainEdits;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Keeps a block a piston has finished moving in the scene until the terrain shows it.
 *
 * <p>Minecraft swaps the moving block entity for the placed block within a tick, but the terrain mesh with that block
 * is built on a worker and installed several frames later. Dropping the moving block at once would leave a hole
 * for those frames. It stays at its last pose instead, for at most {@link #LONGEST_HOLD_NANOS}.
 */
final class MovingBlockHold {
    static final String TYPE_KEY = "minecraft:piston";
    /** Bounds the hold when no mesh follows, as when the moved block was broken on arrival. */
    static final long LONGEST_HOLD_NANOS = 750_000_000L;
    /**
     * How long after it is first missed a block still waits for changes captured later. Another piston of the same
     * column can change it in the same tick, before this block is placed, and a mesh with only that change lacks this
     * block.
     */
    static final long PLACING_NANOS = 100_000_000L;
    /** The same wait in frames, for a game so slow that one frame outlasts {@link #PLACING_NANOS}. */
    static final int PLACING_FRAMES = 2;

    private static final class Block {
        int cx;
        int cz;
        boolean seen;
        /** The column change that brings the placed block. */
        long awaitedEdit;
        /** When the block was first missed; the hold runs from here. */
        long missedAt;
        /** Frames that ended without the block since it was last submitted. */
        int missedFrames;
    }

    private final LongSupplier clock;
    private final Map<Object, Block> blocks = new IdentityHashMap<>();

    MovingBlockHold(LongSupplier clock) {
        this.clock = clock;
    }

    /** Notes a moving block submitted this frame at a block position. */
    void seen(Object owner, int x, int z) {
        Block block = blocks.computeIfAbsent(owner, unused -> new Block());
        block.cx = x >> 4;
        block.cz = z >> 4;
        block.seen = true;
        block.awaitedEdit = TerrainEdits.captured(block.cx, block.cz) + 1L;
        block.missedFrames = 0;
    }

    /** Whether an owner that was not submitted this frame stays; false for one that was, or is no moving block. */
    boolean heldAtEndOfFrame(Object owner) {
        Block block = blocks.get(owner);
        if (block == null || block.seen) {
            return false;
        }
        if (block.missedFrames == 0) {
            block.missedFrames = 1;
            block.missedAt = clock.getAsLong();
        }
        return !released(block);
    }

    /** Forgets released blocks and starts the next frame. */
    void endFrame() {
        for (Iterator<Block> it = blocks.values().iterator(); it.hasNext(); ) {
            Block block = it.next();
            if (!block.seen) {
                // An owner without retained parts was never asked about: nothing of it is held.
                if (block.missedFrames == 0 || released(block)) {
                    it.remove();
                }
                block.missedFrames++;
            }
            block.seen = false;
        }
    }

    void clear() {
        blocks.clear();
    }

    private boolean released(Block block) {
        if (block.missedFrames <= PLACING_FRAMES || clock.getAsLong() - block.missedAt < PLACING_NANOS) {
            block.awaitedEdit = Math.max(block.awaitedEdit, TerrainEdits.captured(block.cx, block.cz));
        }
        return TerrainEdits.published(block.cx, block.cz) >= block.awaitedEdit
                || clock.getAsLong() - block.missedAt > LONGEST_HOLD_NANOS;
    }
}
