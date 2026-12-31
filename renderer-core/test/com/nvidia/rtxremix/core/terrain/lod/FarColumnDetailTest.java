/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.lod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.MaterialInfo;
import com.nvidia.rtxremix.core.terrain.TerrainMaterialSet;
import com.nvidia.rtxremix.minecraft.asset.RemixMaterial;
import org.junit.jupiter.api.Test;

class FarColumnDetailTest {

    private static final float NONE = Float.POSITIVE_INFINITY;

    @Test
    void nearestDistanceIsFromAnywhereInTheCameraChunk() {
        assertEquals(0f, FarColumnDetail.nearestBlocks(0, 0));
        assertEquals(0f, FarColumnDetail.nearestBlocks(1, -1), "a touching column is no distance away");
        assertEquals(16f * 9, FarColumnDetail.nearestBlocks(-10, 0));
        assertEquals(16f * 5, FarColumnDetail.nearestBlocks(4, -5), 1e-3f, "planar, 3-4-5");
    }

    @Test
    void canopyIsDroppedOnlyWhereTheWholeColumnIsPastTheFadeStart() {
        float fadeStart = 0.7f * 64 * 16; // 716.8 blocks
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(45, 0, fadeStart, NONE), "44 chunks: 704 blocks");
        assertEquals(FarColumnDetail.RIPPLED_WATER, FarColumnDetail.flags(46, 0, fadeStart, NONE),
                "45 chunks: 720 blocks");
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(32, 32, fadeStart, NONE),
                "diagonal, 31 * 16 * sqrt 2: 701 blocks");
        assertEquals(FarColumnDetail.RIPPLED_WATER, FarColumnDetail.flags(-33, 33, fadeStart, NONE),
                "diagonal, 32 * 16 * sqrt 2: 724 blocks");
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(500, 500, NONE, NONE), "no cutoff keeps everything");
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(500, 500, Float.NaN, Float.NaN));
    }

    @Test
    void waterIsFlatPastTheFlatWaterDistance() {
        float flat = FarColumnDetail.FLAT_WATER_BLOCKS;
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(32, 0, NONE, flat), "31 chunks: 496 blocks");
        assertEquals(FarColumnDetail.CANOPY, FarColumnDetail.flags(0, -33, NONE, flat), "32 chunks: 512 blocks");
        assertEquals(0, FarColumnDetail.flags(100, 0, 1000f, flat), "far enough for both");
    }

    @Test
    void flatFarWaterIsOffUnlessExplicitlyTurnedOn() {
        // Without its normal map far water is a perfect mirror, so a lake reads as a hole.
        assertFalse(FarColumnDetail.flatFarWaterEnabled(null), "off by default");
        assertFalse(FarColumnDetail.flatFarWaterEnabled(""));
        assertFalse(FarColumnDetail.flatFarWaterEnabled("false"));
        assertFalse(FarColumnDetail.flatFarWaterEnabled("yes"));
        assertTrue(FarColumnDetail.flatFarWaterEnabled("true"));
        assertTrue(FarColumnDetail.flatFarWaterEnabled(" TRUE "));
    }

    @Test
    void withFlatFarWaterOffWaterStaysRippledAtEveryDistance() {
        float off = FarColumnDetail.flatWaterCutoffBlocks(false);
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(33, 0, NONE, off), "just past 512 blocks");
        assertEquals(FarColumnDetail.ALL, FarColumnDetail.flags(-200, 150, NONE, off), "far horizon");
        assertEquals(FarColumnDetail.FLAT_WATER_BLOCKS, FarColumnDetail.flatWaterCutoffBlocks(true));
        assertEquals(FarColumnDetail.CANOPY,
                FarColumnDetail.flags(33, 0, NONE, FarColumnDetail.flatWaterCutoffBlocks(true)));
    }

    @Test
    void theDefaultSettingKeepsRippledWater() {
        if (System.getProperty("rtxremix.flatFarWater") != null) return; // an explicit opt-in run
        assertFalse(FarColumnDetail.FLAT_FAR_WATER);
        assertEquals(Float.POSITIVE_INFINITY, FarColumnDetail.flatWaterCutoffBlocks());
    }

    @Test
    void flatWaterBucketResolvesToTheFlatMaterialOrFallsBackToTheRippledOne() {
        RemixMaterial rippled = new RemixMaterial((MaterialInfo) null);
        RemixMaterial flat = new RemixMaterial((MaterialInfo) null);
        TerrainMaterialSet withoutFlat = new TerrainMaterialSet() {
            @Override public RemixMaterial atlasMaterial(int layerType) { return null; }
            @Override public RemixMaterial atlasSssMaterial(int layerType) { return null; }
            @Override public RemixMaterial waterMaterial() { return rippled; }
        };
        TerrainMaterialSet withFlat = new TerrainMaterialSet() {
            @Override public RemixMaterial atlasMaterial(int layerType) { return null; }
            @Override public RemixMaterial atlasSssMaterial(int layerType) { return null; }
            @Override public RemixMaterial waterMaterial() { return rippled; }
            @Override public RemixMaterial flatWaterMaterial() { return flat; }
        };
        assertSame(rippled, withFlat.materialForBucket("water"));
        assertSame(flat, withFlat.materialForBucket(TerrainMaterialSet.FLAT_WATER_BUCKET));
        assertSame(rippled, withoutFlat.materialForBucket(TerrainMaterialSet.FLAT_WATER_BUCKET));
    }
}
