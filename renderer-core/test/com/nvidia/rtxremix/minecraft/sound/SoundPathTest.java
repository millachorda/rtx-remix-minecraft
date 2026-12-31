/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SoundPathTest {
    /** From a listener at the origin's cell to a source 8 blocks east. */
    private static SourceParams trace(AcousticWorld world, boolean detours) {
        return new SoundPath().trace(world, 0.5, 0.5, 0.5, 8.5, 0.5, 0.5, detours);
    }

    @Test
    void openAirOnlyTakesALittleTreble() {
        SourceParams open = trace(new TestWorld((x, y, z) -> 0), true);
        assertEquals(1.0, open.gain());
        assertEquals(1.0, open.send());
        assertEquals(Math.exp(-0.012 * 8.0), open.gainHf(), 1.0e-9);
    }

    @Test
    void trebleFallsWithDistance() {
        SoundPath path = new SoundPath();
        TestWorld air = new TestWorld((x, y, z) -> 0);
        double last = 1.0;
        for (int d = 1; d < 64; d += 8) {
            double hf = path.trace(air, 0.5, 0.5, 0.5, d + 0.5, 0.5, 0.5, true).gainHf();
            assertTrue(hf < last);
            last = hf;
        }
        assertTrue(last > 0.4, "gentle, but " + last);
    }

    @Test
    void aWallMufflesMoreTheThickerItIs() {
        SourceParams one = trace(TestWorld.wall(TestWorld.STONE, 1), false);
        SourceParams three = trace(TestWorld.wall(TestWorld.STONE, 3), false);
        assertEquals(Math.exp(-0.35), one.gain(), 1.0e-9);
        assertEquals(Math.exp(-1.6 - 0.012 * 8.0), one.gainHf(), 1.0e-9);
        assertTrue(three.gain() < one.gain() && three.gainHf() < one.gainHf());
        assertTrue(three.send() > three.gain(), "the room still carries part of it");
    }

    @Test
    void materialsDiffer() {
        double stone = trace(TestWorld.wall(TestWorld.STONE, 1), false).gainHf();
        double wood = trace(TestWorld.wall(TestWorld.WOOD, 1), false).gainHf();
        double wool = trace(TestWorld.wall(TestWorld.WOOL, 1), false).gainHf();
        double leaves = trace(TestWorld.wall(AcousticWorld.solid(AcousticMaterial.LEAVES, true), 1), false).gainHf();
        assertTrue(wool < stone && stone < wood && wood < leaves);
    }

    @Test
    void theBlockThatMakesTheSoundDoesNotMuffleIt() {
        SourceParams noteBlock = trace(new TestWorld((x, y, z) -> x == 8 && y == 0 && z == 0 ? TestWorld.WOOD : 0), true);
        assertEquals(1.0, noteBlock.gain());
    }

    @Test
    void soundBendsAroundAPillarButNotThroughAWall() {
        double pillar = trace(new TestWorld((x, y, z) -> x == 4 && z == 0 ? TestWorld.STONE : 0), true).gain();
        double wall = trace(TestWorld.wall(TestWorld.STONE, 1), true).gain();
        assertTrue(pillar > wall + 0.1, pillar + " vs " + wall);
        assertTrue(wall < 0.75);
    }

    @Test
    void aSolidCornerNextToTheListenerDoesNotLeak() {
        // The detour to each side runs into the walls of a corridor one block wide.
        TestWorld corridor = new TestWorld((x, y, z) -> z != 0 || x == 3 ? TestWorld.STONE : 0);
        assertTrue(trace(corridor, true).gain() <= Math.exp(-0.35) + 1.0e-9);
    }

    @Test
    void liquidsMuffleListenerAndSource() {
        TestWorld sea = new TestWorld((x, y, z) -> AcousticWorld.WATER);
        TestWorld shore = new TestWorld((x, y, z) -> x < 4 ? AcousticWorld.WATER : 0);
        TestWorld pool = new TestWorld((x, y, z) -> x < 4 ? 0 : AcousticWorld.WATER);
        TestWorld lava = new TestWorld((x, y, z) -> x < 4 ? AcousticWorld.LAVA : 0);
        double air = trace(new TestWorld((x, y, z) -> 0), true).gainHf();
        assertTrue(trace(sea, true).gainHf() < 0.3 * air);
        assertTrue(trace(shore, true).gainHf() < 0.1 * air);
        assertEquals(trace(shore, true), trace(pool, true));
        assertTrue(trace(lava, true).gain() < trace(shore, true).gain());
    }

    @Test
    void aHeadAboveTheSurfaceOfItsCellIsDry() {
        TestWorld lake = new TestWorld((x, y, z) -> y <= 0 ? AcousticWorld.WATER : 0);
        assertEquals(AcousticWorld.WATER, AcousticWorld.liquidAt(lake, 0.5, 0.8, 0.5));
        assertEquals(0, AcousticWorld.liquidAt(lake, 0.5, 0.95, 0.5));
        assertEquals(AcousticWorld.WATER, AcousticWorld.liquidAt(lake, 0.5, -0.05, 0.5));
    }

    @Test
    void aSourceDeepInRockIsNotFollowedToTheEnd() {
        TestWorld rock = new TestWorld((x, y, z) -> TestWorld.STONE);
        new SoundPath().trace(rock, 0.5, 0.5, 0.5, 120.5, 0.5, 0.5, true);
        assertTrue(rock.samples < 20, "samples " + rock.samples);
    }

    @Test
    void nothingIsEverFullySilentOrNotANumber() {
        TestWorld rock = new TestWorld((x, y, z) -> TestWorld.STONE);
        SourceParams buried = new SoundPath().trace(rock, 0.5, 0.5, 0.5, 40.5, 9.5, -20.5, true);
        assertEquals(SoundPath.MIN_GAIN, buried.gain());
        assertEquals(SoundPath.MIN_GAIN_HF, buried.gainHf());
        SourceParams same = new SoundPath().trace(rock, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5, true);
        assertEquals(1.0, same.gain());
        SourceParams above = new SoundPath().trace(rock, 0.5, 0.5, 0.5, 0.5, 5.5, 0.5, true);
        assertTrue(above.gain() > 0.0 && above.gain() < 1.0);
    }
}
