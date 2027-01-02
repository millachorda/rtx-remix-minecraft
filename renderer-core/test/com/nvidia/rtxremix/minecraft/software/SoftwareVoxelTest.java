/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.minecraft.software.MaterialTable.Description;
import com.nvidia.rtxremix.minecraft.software.MaterialTable.Layer;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The software renderer's CPU side: voxels, materials, window, light grid, resolution, sky. */
class SoftwareVoxelTest {
    private static final double[] FULL = {0, 0, 0, 1, 1, 1};

    private static int classify(double[] boxes, Layer layer, boolean pane, boolean water, boolean lava) {
        Description d = new Description();
        MaterialTable.classify(d, boxes, true, layer, pane, water, lava);
        return d.kind;
    }

    @Test
    void blocksGetTheShapeRaysMeet() {
        double[] none = {};
        double[] slab = {0, 0, 0, 1, .5, 1};
        double[] fence = {.375, 0, .375, .625, 1.5, .625};
        assertEquals(Voxels.CUBE, classify(FULL, Layer.OPAQUE, false, false, false));
        assertEquals(Voxels.CUTOUT, classify(FULL, Layer.CUTOUT, false, false, false), "leaves");
        assertEquals(Voxels.OPEN, classify(FULL, Layer.TRANSLUCENT, false, false, false), "stained glass");
        assertEquals(Voxels.OCTANTS, classify(slab, Layer.OPAQUE, false, false, false));
        assertEquals(Voxels.BOX, classify(fence, Layer.OPAQUE, false, false, false));
        assertEquals(Voxels.OPEN, classify(fence, Layer.CUTOUT, true, false, false), "bars");
        assertEquals(Voxels.OPEN, classify(none, Layer.CUTOUT, false, false, false), "grass");
        assertEquals(Voxels.WATER, classify(none, Layer.CUTOUT, false, true, false), "water and seagrass");
        assertEquals(Voxels.OCTANTS, classify(slab, Layer.OPAQUE, false, true, false), "waterlogged slab");
        assertEquals(Voxels.CUBE, classify(none, Layer.OPAQUE, false, false, true), "lava");
        Description barrier = new Description();
        MaterialTable.classify(barrier, FULL, false, Layer.OPAQUE, false, false, false);
        assertEquals(Voxels.OPEN, barrier.kind, "invisible blocks cast no shadow");
    }

    @Test
    void stairsKeepTheirMissingCorner() {
        Description d = new Description();
        MaterialTable.shape(d, new double[] {0, 0, 0, 1, .5, 1, .5, .5, 0, 1, 1, 1});
        assertEquals(Voxels.OCTANTS, d.kind);
        // x + 2y + 4z: the whole lower half, and the upper half where x is 1.
        assertEquals(0b1011_1011, d.octants);
    }

    @Test
    void equalMaterialsShareAnIdAndAFullTableFallsBack() {
        MaterialTable table = new MaterialTable();
        Description a = new Description();
        a.tint = 0x112233;
        int id = table.add(a);
        assertEquals(id, table.add(a));
        a.emission = 14;
        int lamp = table.add(a);
        assertNotEquals(id, lamp);
        assertTrue(table.isLight(lamp));
        assertFalse(table.isLight(id));
        a.areaLight = true;
        assertFalse(table.isLight(table.add(a)), "lava is found by bounced rays, not listed");
        a.areaLight = false;
        a.emission = 0;
        for (int i = 0; i < Voxels.MAX_MATERIALS + 10; i++) {
            a.tint = i;
            table.add(a);
        }
        assertEquals(Voxels.MAX_MATERIALS, table.size());
        a.tint = 0xABCDEF;
        assertEquals(MaterialTable.FALLBACK, table.add(a));
        MaterialTable.Pending pending = table.takePending();
        assertEquals(0, pending.firstId());
        assertEquals(Voxels.MAX_MATERIALS * MaterialTable.STRIDE, pending.rows().length);
        assertNull(table.takePending());
        table.clear();
        assertEquals(2, table.size());
    }

    @Test
    void airKnowsTheEmptyCubeAroundIt() {
        MaterialTable table = new MaterialTable();
        int[] ids = new int[Voxels.VOLUME];
        assertTrue(Voxels.encode(ids, openSky(), table).isEmpty());
        ids[Voxels.index(0, 0, 0)] = 1;
        short[] voxels = Voxels.encode(ids, openSky(), table).voxels();
        assertEquals(1, voxels[0] & 0x1fff);
        assertEquals(0, voxels[Voxels.index(1, 0, 0)] >> 13 & 7);
        assertEquals(1, voxels[Voxels.index(2, 1, 1)] >> 13 & 7);
        assertEquals(2, voxels[Voxels.index(5, 0, 0)] >> 13 & 7);
        assertEquals(3, voxels[Voxels.index(15, 15, 15)] >> 13 & 7);
        // No air voxel may claim a cube that holds a block.
        for (int i = 1; i < Voxels.VOLUME; i++) {
            int size = 1 << (voxels[i] >> 13 & 7);
            assertTrue((i & 15) >= size || (i >> 4 & 15) >= size || i >> 8 >= size, "voxel " + i);
        }
    }

    private static byte[] openSky() {
        byte[] sky = new byte[Voxels.VOLUME];
        Arrays.fill(sky, (byte) 15);
        return sky;
    }

    @Test
    void wallsBorrowTheSkyLightBesideThem() {
        MaterialTable table = new MaterialTable();
        int[] ids = new int[Voxels.VOLUME];
        byte[] sky = new byte[Voxels.VOLUME];
        assertNull(Voxels.encode(ids, openSky(), table).light(), "open air needs no light of its own");
        assertEquals(0, Voxels.encode(ids, sky, table).light()[1], "a cave of air is dark");
        ids[Voxels.index(5, 5, 5)] = 1;
        sky[Voxels.index(6, 5, 5)] = (byte) (15 | 7 << 4);
        byte[] light = Voxels.encode(ids, sky, table).light();
        assertEquals((byte) 255, light[Voxels.index(5, 5, 5) * 2 + 1]);
        assertEquals((byte) (7 * 17), light[Voxels.index(5, 5, 5) * 2], "lamp light too");
        assertEquals(0, light[Voxels.index(4, 5, 5) * 2 + 1], "air keeps its own light");
    }

    @Test
    void buriedLightsAreNotListed() {
        MaterialTable table = new MaterialTable();
        Description lamp = new Description();
        lamp.emission = 15;
        int light = table.add(lamp);
        int[] ids = new int[Voxels.VOLUME];
        for (int x = 4; x < 9; x++) {
            for (int y = 4; y < 9; y++) {
                for (int z = 4; z < 9; z++) {
                    ids[Voxels.index(x, y, z)] = 1;
                }
            }
        }
        ids[Voxels.index(6, 6, 6)] = light;
        assertEquals(0, Voxels.encode(ids, openSky(), table).lights().length);
        ids[Voxels.index(6, 6, 7)] = 0;
        assertArrayEquals(new int[] {Voxels.index(6, 6, 6) << 13 | light}, Voxels.encode(ids, openSky(), table).lights());
    }

    @Test
    void windowReplacesOnlyWhatLeft() {
        VoxelWindow window = new VoxelWindow();
        Set<Integer> replaced = new HashSet<>();
        assertTrue(window.follow(-3, 4, 1000, replaced::add));
        assertEquals(VoxelWindow.SLOTS, replaced.size());
        for (int slot = 0; slot < VoxelWindow.SLOTS; slot++) {
            int x = window.sectionX(slot);
            int y = window.sectionY(slot);
            int z = window.sectionZ(slot);
            assertTrue(window.contains(x, y, z));
            assertEquals(slot, VoxelWindow.slot(x, y, z));
        }
        int first = window.takeDirty();
        assertTrue(Math.abs(window.sectionX(first) + 3) <= 1 && Math.abs(window.sectionZ(first) - 1000) <= 1,
                "the camera's surroundings come first");
        int left = 1;
        while (window.takeDirty() >= 0) {
            left++;
        }
        assertEquals(VoxelWindow.SLOTS, left);

        replaced.clear();
        assertFalse(window.follow(-2, 4, 1000, replaced::add), "one section of slack");
        assertTrue(window.follow(-1, 4, 1000, replaced::add));
        assertEquals(2 * 16 * 16, replaced.size());
        for (int slot : replaced) {
            assertTrue(window.sectionX(slot) >= -3 + 8, "only the side walked towards is new");
        }
        assertEquals(replaced.size(), window.dirtyCount());
        window.markDirty(500, 0, 0);
        assertEquals(replaced.size(), window.dirtyCount(), "outside the window");
        window.markDirty(-1, 4, 1000);
        window.markDirty(-1, 4, 1000);
        assertEquals(replaced.size() + 1, window.dirtyCount());
        assertEquals(VoxelWindow.slot(-1, 4, 1000), window.takeDirty());
        window.reset();
        assertEquals(-1, window.takeDirty());
    }

    @Test
    void cellsKeepTheirStrongestLights() {
        float[] lights = new float[LightGrid.LIGHT_STRIDE * 12];
        for (int i = 0; i < 12; i++) {
            lights[i * 8] = 100;
            lights[i * 8 + 1] = 100;
            lights[i * 8 + 2] = 100;
            lights[i * 8 + 3] = 10;
            lights[i * 8 + 7] = i + 1;
        }
        LightGrid.Result grid = LightGrid.build(lights);
        int cell = (12 + LightGrid.EDGE * (12 + LightGrid.EDGE * 12)) * LightGrid.PER_CELL;
        for (int i = 0; i < 8; i++) {
            assertEquals(12 - i, grid.cells()[cell + i]);
        }
        assertEquals(0, grid.cells()[0], "out of reach");
        assertEquals(LightGrid.MAX_LIGHTS,
                LightGrid.build(new float[LightGrid.LIGHT_STRIDE * (LightGrid.MAX_LIGHTS + 5)]).count());
    }

    @Test
    void resolutionStartsLowAndFollowsTheGpuBudget() {
        ResolutionGovernor slow = new ResolutionGovernor(6, true);
        assertEquals(0, slow.level());
        assertFalse(slow.bounce());
        for (int i = 0; i < 2000; i++) {
            slow.sample(20);
        }
        assertEquals(0, slow.level());
        ResolutionGovernor fast = new ResolutionGovernor(6, true);
        for (int i = 0; i < 400; i++) {
            fast.sample(0.2);
        }
        assertEquals(ResolutionGovernor.SCALES.length - 1, fast.level(), "a fast GPU is not kept waiting");
        for (int i = 0; i < 24; i++) {
            fast.sample(9);
        }
        assertEquals(ResolutionGovernor.SCALES.length - 2, fast.level());
    }

    @Test
    void withoutGpuTimesTheFrameRateDecides() {
        ResolutionGovernor mac = new ResolutionGovernor(6, false);
        // 60 frames a second until level 3, which costs a third of them.
        int highest = 0;
        for (int i = 0; i < 1000; i++) {
            mac.sample(mac.level() < 3 ? 16.7 : 30);
            highest = Math.max(highest, mac.level());
        }
        assertEquals(3, highest);
        assertEquals(2, mac.level(), "falls back to what kept 60");
        ResolutionGovernor middling = new ResolutionGovernor(6, false);
        for (int i = 0; i < 3000; i++) {
            middling.sample(21);
        }
        assertEquals(0, middling.level());
    }

    @Test
    void anUnusablySlowComputerIsToldOnce() {
        ResolutionGovernor governor = new ResolutionGovernor(6, false);
        int told = 0;
        for (int i = 0; i < 1000; i++) {
            told += governor.becameUnusable(90) ? 1 : 0;
        }
        assertEquals(1, told);
        ResolutionGovernor hitching = new ResolutionGovernor(6, false);
        for (int i = 0; i < 5000; i++) {
            assertFalse(hitching.becameUnusable(i % 10 == 0 ? 120 : 20), "hitches are not slowness");
        }
    }

    @Test
    void aStartThatDiedHoldsBackOneLaunch(@TempDir Path directory) {
        Path mark = directory.resolve("config/rtxremix-software.starting");
        StartGuard first = new StartGuard(mark);
        assertFalse(first.takeFailure(), "nothing ever went wrong");
        first.starting();
        first.frameDrawn();
        // The process dies here; the next launch finds the mark, the one after it does not.
        assertTrue(new StartGuard(mark).takeFailure());
        assertFalse(new StartGuard(mark).takeFailure());
        StartGuard good = new StartGuard(mark);
        good.starting();
        for (int i = 0; i < StartGuard.GOOD_FRAMES; i++) {
            good.frameDrawn();
        }
        assertFalse(new StartGuard(mark).takeFailure());
        good.starting();
        good.settled();
        assertFalse(new StartGuard(mark).takeFailure(), "a handled failure or a normal exit is no crash");
    }

    @Test
    void onlySoManyEntitiesCastShadows() {
        SoftwareFrame frame = new SoftwareFrame();
        frame.addEntity(1, 64, 3, 0.1, 0.1, false);
        assertEquals(0, frame.entityCount, "dropped arrows are too small");
        for (int i = 0; i < 100; i++) {
            frame.addEntity(1, 64, 3, 0.6, 1.8, true);
        }
        assertEquals(SoftwareFrame.MAX_ENTITIES, frame.entityCount);
        assertEquals(64.9, frame.entities[1], 1e-9);
        assertEquals(1, frame.entities[5]);
    }

    @Test
    void sunAndMoonTakeTurns() {
        SoftwareFrame frame = new SoftwareFrame();
        SkyLight sky = new SkyLight();
        sky.update(frame);
        assertEquals(0, sky.direction[0], 1e-6);
        assertTrue(sky.direction[1] > 0.9);
        float noon = sky.sun[1];
        frame.sunAngle = (float) (Math.PI / 4);
        sky.update(frame);
        assertTrue(sky.direction[0] < 0, "the afternoon sun is in the west");
        frame.sunAngle = (float) Math.PI;
        sky.update(frame);
        assertTrue(sky.direction[1] > 0.9 && sky.sun[1] > 0 && sky.sun[1] < noon / 10);
        frame.hasSkyLight = false;
        sky.update(frame);
        assertEquals(0, sky.sun[1]);
        assertTrue(sky.zenith[0] > 0);
    }

    @Test
    void thePicturesSkyFollowsTheDay() {
        SoftwareFrame frame = new SoftwareFrame();
        System.arraycopy(new float[] {0.47f, 0.65f, 1}, 0, frame.skyColor, 0, 3);
        SkyLight sky = new SkyLight();
        sky.update(frame);
        assertEquals(1, sky.share);
        assertTrue(sky.top[2] > sky.top[0] && sky.low[1] > sky.top[1], "blue overhead, pale at the horizon");
        float noon = sky.low[1];
        frame.sunAngle = (float) Math.PI * 0.47f;
        sky.update(frame);
        assertTrue(sky.glow[0] > 2 * sky.glow[2], "a low sun glows warm");
        frame.sunAngle = (float) Math.PI;
        Arrays.fill(frame.skyColor, 0);
        sky.update(frame);
        assertTrue(sky.low[1] > 0 && sky.low[1] < noon / 10, "night is dark, not black");
        frame.fogRange[1] = 5;
        sky.update(frame);
        assertEquals(0, sky.share, "blindness keeps its own fog");
        frame.fogRange[1] = 2e9f;
        frame.cameraInWater = true;
        sky.update(frame);
        assertEquals(0, sky.share);
    }

    @Test
    void onlyGlassColoursLight() {
        MaterialTable table = new MaterialTable();
        Description glass = new Description();
        MaterialTable.classify(glass, FULL, true, Layer.TRANSLUCENT, false, false, false);
        Description water = new Description();
        MaterialTable.classify(water, new double[0], true, Layer.TRANSLUCENT, false, true, false);
        assertTrue(glass.glass);
        assertFalse(water.glass);
        water.kind = glass.kind;
        water.waterlogged = false;
        assertNotEquals(table.add(glass), table.add(water), "the flag reaches the packed material");
    }
}
