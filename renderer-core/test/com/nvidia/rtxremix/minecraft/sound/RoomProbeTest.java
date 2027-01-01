/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RoomProbeTest {
    private static RoomProbe probe(AcousticWorld world) {
        RoomProbe probe = new RoomProbe(48, 48.0);
        probe.advance(world, 0.5, 0.5, 0.5, 48);
        return probe;
    }

    private static ReverbParams reverb(AcousticWorld world) {
        return probe(world).reverb(0);
    }

    @Test
    void theMeanDistanceFollowsTheRoomSize() {
        double small = probe(TestWorld.room(2, 1, TestWorld.STONE)).meanDistance;
        double large = probe(TestWorld.room(12, 8, TestWorld.STONE)).meanDistance;
        assertTrue(small > 1.0 && small < 3.0, "small " + small);
        assertTrue(large > 8.0 && large < 16.0, "large " + large);
    }

    @Test
    void aCaveIsLongAndDarkAndAWoodenRoomShort() {
        ReverbParams cave = reverb(TestWorld.room(12, 8, TestWorld.STONE));
        ReverbParams cabin = reverb(TestWorld.room(2, 1, TestWorld.WOOD));
        assertTrue(cave.decay() > 2.5 && cave.decay() < 8.0, "cave " + cave);
        assertTrue(cave.decayHfRatio() < 0.6, "cave " + cave);
        assertTrue(cabin.decay() < 0.8, "cabin " + cabin);
        assertTrue(cave.level() > 1.5 * cabin.level());
        assertTrue(cave.reflectionsDelay() > cabin.reflectionsDelay());
    }

    @Test
    void anOpenFieldHasAlmostNoEcho() {
        RoomProbe probe = probe(TestWorld.field());
        assertTrue(probe.openness > 0.45, "open " + probe.openness);
        assertTrue(probe.reverb(0).level() < 0.05, "field " + probe.reverb(0));
    }

    @Test
    void nothingAroundIsSilentAndFinite() {
        ReverbParams empty = reverb(new TestWorld((x, y, z) -> 0));
        assertEquals(0.0, empty.level());
        assertTrue(empty.decay() >= 0.1 && Double.isFinite(empty.decayHfRatio()));
    }

    @Test
    void woolDampsTheSameRoom() {
        ReverbParams stone = reverb(TestWorld.room(4, 2, TestWorld.STONE));
        ReverbParams wool = reverb(TestWorld.room(4, 2, TestWorld.WOOL));
        assertTrue(wool.decay() < stone.decay() / 4.0);
        assertTrue(wool.level() < stone.level() / 2.0);
    }

    @Test
    void everyValueStaysInsideEfxLimits() {
        for (int size = 1; size < 46; size += 5) {
            for (AcousticMaterial material : AcousticMaterial.values()) {
                ReverbParams r = reverb(TestWorld.room(size, size, AcousticWorld.solid(material, true)));
                assertTrue(r.level() >= 0.0 && r.level() <= 1.0, r.toString());
                assertTrue(r.decay() >= 0.1 && r.decay() <= 20.0, r.toString());
                assertTrue(r.decayHfRatio() >= 0.1 && r.decayHfRatio() <= 2.0, r.toString());
                assertTrue(r.reflectionsDelay() <= 0.3 && r.lateDelay() <= 0.1, r.toString());
            }
        }
    }

    @Test
    void theWorkIsSpreadOverTicks() {
        TestWorld world = TestWorld.room(5, 3, TestWorld.STONE);
        RoomProbe probe = new RoomProbe(24, 32.0);
        for (int i = 0; i < 7; i++) {
            probe.advance(world, 0.5, 0.5, 0.5, 3);
        }
        assertFalse(probe.ready());
        probe.advance(world, 0.5, 0.5, 0.5, 3);
        assertTrue(probe.ready());
        world.samples = 0;
        probe.advance(world, 0.5, 0.5, 0.5, 3);
        assertTrue(world.samples < 3 * 20, "samples " + world.samples);
    }

    @Test
    void aSlabFloorCountsOnlyWhereItIsSolid() {
        int slab = AcousticWorld.solid(AcousticMaterial.STONE, false);
        RoomProbe probe = probe(new TestWorld((x, y, z) -> y == -1 ? slab : 0));
        assertTrue(probe.openness > 0.4 && probe.openness < 0.7, "open " + probe.openness);
    }
}
