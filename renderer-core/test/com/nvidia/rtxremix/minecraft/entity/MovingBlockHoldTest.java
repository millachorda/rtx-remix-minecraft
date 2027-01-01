/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.nvidia.rtxremix.minecraft.terrain.TerrainEditsAccess;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovingBlockHoldTest {
    private static final int CX = 3;
    private static final int CZ = -2;
    private final long[] now = {1_000L};
    private final MovingBlockHold hold = new MovingBlockHold(() -> now[0]);
    private final Object block = new Object();

    private void moveOneFrame() {
        hold.seen(block, CX * 16 + 5, CZ * 16 + 5);
        assertFalse(hold.heldAtEndOfFrame(block));
        hold.endFrame();
    }

    @AfterEach
    void forgetColumn() {
        TerrainEditsAccess.forget(CX, CZ);
    }

    @Test
    void staysUntilTheMeshWithThePlacedBlockShows() {
        TerrainEditsAccess.captured(CX, CZ, 7);
        moveOneFrame();
        TerrainEditsAccess.published(CX, CZ, 7);
        assertTrue(hold.heldAtEndOfFrame(block), "that mesh is older than the placed block");
        hold.endFrame();
        TerrainEditsAccess.captured(CX, CZ, 8);
        assertTrue(hold.heldAtEndOfFrame(block));
        TerrainEditsAccess.published(CX, CZ, 8);
        assertFalse(hold.heldAtEndOfFrame(block));
    }

    @Test
    void anotherPistonOfTheColumnDoesNotReleaseIt() {
        TerrainEditsAccess.captured(CX, CZ, 7);
        moveOneFrame();
        TerrainEditsAccess.captured(CX, CZ, 8);
        TerrainEditsAccess.captured(CX, CZ, 9);
        TerrainEditsAccess.published(CX, CZ, 8);
        assertTrue(hold.heldAtEndOfFrame(block), "change 8 was the other piston's");
        hold.endFrame();
        assertTrue(hold.heldAtEndOfFrame(block));
        hold.endFrame();
        now[0] += MovingBlockHold.PLACING_NANOS;
        TerrainEditsAccess.captured(CX, CZ, 10);
        TerrainEditsAccess.published(CX, CZ, 9);
        assertFalse(hold.heldAtEndOfFrame(block), "later changes are not waited for");
    }

    @Test
    void aSlowGameWaitsForThePlacedBlockToo() {
        TerrainEditsAccess.captured(CX, CZ, 7);
        moveOneFrame();
        now[0] += 3 * MovingBlockHold.PLACING_NANOS;
        TerrainEditsAccess.captured(CX, CZ, 9);
        TerrainEditsAccess.published(CX, CZ, 8);
        assertTrue(hold.heldAtEndOfFrame(block), "one frame outlasts the wait, and change 8 was another piston's");
        hold.endFrame();
        now[0] += 3 * MovingBlockHold.PLACING_NANOS / 2;
        TerrainEditsAccess.published(CX, CZ, 9);
        assertFalse(hold.heldAtEndOfFrame(block));
    }

    @Test
    void givesUpWhenNoMeshFollows() {
        moveOneFrame();
        assertTrue(hold.heldAtEndOfFrame(block));
        now[0] += MovingBlockHold.LONGEST_HOLD_NANOS;
        assertTrue(hold.heldAtEndOfFrame(block));
        now[0]++;
        assertFalse(hold.heldAtEndOfFrame(block));
        hold.endFrame();
        now[0] = 1_000L;
        assertFalse(hold.heldAtEndOfFrame(block), "a released block is forgotten");
    }

    @Test
    void otherOwnersAreNeverHeld() {
        moveOneFrame();
        assertFalse(hold.heldAtEndOfFrame(new Object()));
    }

    @Test
    void theRegistryKeepsHeldOwnersAndRetiresTheRest() {
        RetainedEntityPartRegistry<Object, String> registry = new RetainedEntityPartRegistry<>();
        Object other = new Object();
        registry.beginFrame();
        registry.retain(block, 0, 0, 0, part -> true, () -> "moving", part -> { });
        registry.retain(other, 0, 0, 0, part -> true, () -> "other", part -> { });
        registry.endFrame(part -> { });
        List<String> retired = new ArrayList<>();
        registry.beginFrame();
        registry.endFrame(retired::add, owner -> owner == block);
        assertEquals(List.of("other"), retired);
        registry.beginFrame();
        registry.endFrame(retired::add);
        assertEquals(List.of("other", "moving"), retired);
        assertEquals(0, registry.size());
    }
}
