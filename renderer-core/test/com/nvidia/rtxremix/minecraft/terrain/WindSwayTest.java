/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import com.nvidia.rtxremix.ErrorCode;
import com.nvidia.rtxremix.HardcodedVertex;
import com.nvidia.rtxremix.Transform;
import com.nvidia.rtxremix.core.terrain.TerrainSectionSnapshot;
import com.nvidia.rtxremix.minecraft.RenderOrigin;
import com.nvidia.rtxremix.minecraft.terrain.capture.DirectQuadWriter;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionMeshData;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WindSwayTest {
    private static final int PLANT = DirectQuadWriter.FLAG_SWAY | DirectQuadWriter.FLAG_SWAY_ROOTED;
    private static final RenderOrigin WORLD_ZERO = new RenderOrigin((x, y, z) -> ErrorCode.SUCCESS);

    @Test
    void clustersStandWhereTheirColumnDoesWhereverTheOriginIs() {
        RenderOrigin moved = new RenderOrigin((x, y, z) -> ErrorCode.SUCCESS);
        assertTrue(moved.update(new Object(), -377, 300, 1030));
        for (int cluster : new int[] {clusterOf(0, 2, 70, 2),
                clusterOf(DirectQuadWriter.FLAG_SWAY_ROOTED, 3, 70, 5)}) {
            Transform still = Transform.identity();
            Transform t = Transform.identity();
            storm().pose(cluster, -384, 1024, WORLD_ZERO, still);
            storm().pose(cluster, -384, 1024, moved, t);
            float[] a = moved(still, 3, 70, 5);
            float[] b = moved(t, 3, 70, 5);
            assertEquals(a[0] - moved.x(), b[0], 1e-3);
            assertEquals(a[1] - moved.y(), b[1], 1e-3);
            assertEquals(a[2] - moved.z(), b[2], 1e-3);
        }
    }

    @Test
    void rainAndThunderStrengthenTheWind() {
        assertEquals(WindSway.CALM, WindSway.targetStrength(0f, 0f));
        assertEquals(WindSway.RAIN, WindSway.targetStrength(1f, 0f), 1e-6f);
        assertEquals(WindSway.THUNDER, WindSway.targetStrength(1f, 1f), 1e-6f);
        WindSway wind = new WindSway();
        for (int i = 0; i < 600; i++) wind.advance(1 / 60.0, 1f, 1f);
        assertEquals(WindSway.THUNDER, wind.strength(), 0.01f);
    }

    @Test
    void theLeanIsBoundedAndContinuousInSpaceAndTime() {
        float[] a = new float[2];
        float[] b = new float[2];
        for (int i = 0; i < 4000; i++) {
            double x = -30_000 + i * 17.3;
            double z = 12_000 - i * 5.9;
            double t = i * 0.37;
            WindSway.lean(x, z, t, 1f, a);
            assertTrue(Math.hypot(a[0], a[1]) <= 1.05, "within the reach");
            WindSway.lean(x + 0.05, z, t, 1f, b);
            assertTrue(Math.hypot(a[0] - b[0], a[1] - b[1]) < 0.02, "neighbours move together");
            WindSway.lean(x, z, t + 1 / 60.0, 1f, b);
            assertTrue(Math.hypot(a[0] - b[0], a[1] - b[1]) < 0.03, "no jump between frames");
        }
        WindSway.lean(5, 5, 5, 0f, a);
        assertEquals(0f, Math.abs(a[0]) + Math.abs(a[1]));
    }

    @Test
    void gustsTravelDownwind() {
        // The same gust is found further downwind a second later, not where it was.
        double here = 0;
        double followed = 0;
        for (int i = 0; i < 400; i++) {
            double x = i * 3.1;
            double before = WindSway.gust(x, 0, 10);
            here += Math.abs(WindSway.gust(x, 0, 11) - before);
            followed += Math.abs(WindSway.gust(x + 9 * 0.8, 9 * 0.6, 11) - before);
        }
        assertTrue(followed < here * 0.25, followed + " against " + here);
    }

    /** The cluster of one upright quad at block (x, y, z) with the given kind flags. */
    private static int clusterOf(int flags, int x, int y, int z) {
        ByteBuffer in = ByteBuffer.allocate(4 * HardcodedVertex.STRIDE).order(ByteOrder.LITTLE_ENDIAN);
        int sectionY = Math.floorDiv(y, 16) * 16;
        for (int v = 0; v < 4; v++) {
            int o = v * HardcodedVertex.STRIDE;
            in.putFloat(o, x + (v < 2 ? 0.1f : 0.9f));
            in.putFloat(o + 4, y - sectionY + (v % 3 == 0 ? 0f : 1f));
            in.putFloat(o + 8, z + (v < 2 ? 0.1f : 0.9f));
            in.putInt(o + DirectQuadWriter.VERTEX_FLAGS_OFFSET,
                    DirectQuadWriter.FLAG_SWAY | flags | DirectQuadWriter.swayBlockY(y));
        }
        float[] openSky = new float[256];
        java.util.Arrays.fill(openSky, Float.NEGATIVE_INFINITY);
        return WindSway.cluster(in, 0, sectionY, openSky);
    }

    private static float[] moved(Transform t, float x, float y, float z) {
        float[] m = t.matrix;
        return new float[] {m[0] * x + m[1] * y + m[2] * z + m[3],
            m[4] * x + m[5] * y + m[6] * z + m[7], m[8] * x + m[9] * y + m[10] * z + m[11]};
    }

    private static float shift(Transform t, float x, float y, float z) {
        float[] p = moved(t, x, y, z);
        return (float) Math.hypot(p[0] - x - 32, p[2] - z + 48);
    }

    private static WindSway storm() {
        WindSway wind = new WindSway();
        for (int i = 0; i < 100; i++) wind.advance(0.2, 1f, 1f);
        return wind;
    }

    @Test
    void aPlantIsHeldAtItsRootAndATallOneBendsAsOne() {
        int rooted = DirectQuadWriter.FLAG_SWAY_ROOTED;
        for (int y : new int[] {69, 64, -61}) {
            int low = clusterOf(rooted, 3, y, 5);
            assertEquals(low, clusterOf(rooted | DirectQuadWriter.FLAG_SWAY_FAR_HALF, 3, y + 1, 5),
                    "both halves share a cluster at " + y);
            Transform t = Transform.identity();
            storm().pose(low, 32, -48, WORLD_ZERO, t);
            assertEquals(0f, shift(t, 3.5f, y, 5.5f), 1e-4f, "rooted at " + y);
            assertEquals(y, moved(t, 3.5f, y, 5.5f)[1], 1e-4f);
            float tip = shift(t, 3.5f, y + 1, 5.5f);
            assertTrue(tip > 0.01f && tip < 0.3f, "the tip moves " + tip);
            assertTrue(moved(t, 3.5f, y + 1, 5.5f)[1] < y + 1, "and dips");
        }
        int hanging = clusterOf(rooted | DirectQuadWriter.FLAG_SWAY_HANGS, 3, 40, 5);
        Transform t = Transform.identity();
        storm().pose(hanging, 32, -48, WORLD_ZERO, t);
        assertEquals(0f, shift(t, 3.5f, 41, 5.5f), 1e-4f, "held at the top");
        assertTrue(shift(t, 3.5f, 40, 5.5f) > 0.01f);
    }

    @Test
    void leafClustersMeetWithoutASeam() {
        WindSway wind = storm();
        Transform west = Transform.identity();
        Transform east = Transform.identity();
        for (int i = 0; i < 200; i++) {
            wind.advance(0.05, 1f, 1f);
            wind.pose(clusterOf(0, 2, 70, 2), 32, -48, WORLD_ZERO, west);
            wind.pose(clusterOf(0, 10, 70, 2), 32, -48, WORLD_ZERO, east);
            float[] a = moved(west, 8, 70, 4);
            float[] b = moved(east, 8, 70, 4);
            assertTrue(Math.hypot(a[0] - b[0], a[2] - b[2]) < 0.012, "seam in a storm");
        }
    }

    @Test
    void withoutWindEverythingStandsWhereItWasBuilt() {
        WindSway wind = new WindSway();
        float[] none = new float[2];
        WindSway.lean(3, 4, 5, 0f, none);
        assertEquals(0f, none[0]);
        Transform t = Transform.identity();
        wind.pose(clusterOf(DirectQuadWriter.FLAG_SWAY_FAINT, 9, 70, 9), 32, -48, WORLD_ZERO, t);
        assertTrue(shift(t, 9, 70, 9) < 0.0625f, "vines stay off their wall");
    }

    @Test
    void plantsUnderARoofStayStillAndUnderATreeDoNot() {
        int plant = PLANT | DirectQuadWriter.swayBlockY(3);
        for (int cover : new int[] {-1, 0, DirectQuadWriter.FLAG_CANOPY}) {
            ByteBuffer in = ByteBuffer.allocate(12 * HardcodedVertex.STRIDE).order(ByteOrder.LITTLE_ENDIAN);
            quad(in, 0, 3f, 0, 1f);      // the ground it stands on
            quad(in, 1, 3f, plant, 0f);
            quad(in, 2, 9f, Math.max(0, cover), cover < 0 ? 0f : 1f);
            float[] roofs = WindSway.roofs(List.of(new TerrainSectionSnapshot(0, 64, 0,
                    new SectionMeshData(List.of(new SectionMeshData.Surface(
                            0, "solid", in, 12, 18, true))))));
            assertEquals(cover != 0,
                    WindSway.cluster(in, 4 * HardcodedVertex.STRIDE, 64, roofs) != WindSway.STILL, "cover " + cover);
        }
    }

    private static void quad(ByteBuffer out, int quad, float y, int flags, float up) {
        for (int v = 0; v < 4; v++) {
            int o = (quad * 4 + v) * HardcodedVertex.STRIDE;
            out.putFloat(o, v < 2 ? 5f : 6f);
            out.putFloat(o + 4, y);
            out.putFloat(o + 8, v % 2 == 0 ? 7f : 8f);
            out.putFloat(o + 16, up);
            out.putInt(o + DirectQuadWriter.VERTEX_FLAGS_OFFSET, flags);
        }
    }

    @Test
    void theSettingChoosesTheReach() {
        assertEquals(0, WindSway.radiusBlocks(WindSway.OFF));
        assertTrue(WindSway.radiusBlocks(WindSway.LOW) < WindSway.radiusBlocks(WindSway.HIGH));
    }
}
