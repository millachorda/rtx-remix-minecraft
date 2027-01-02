/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.core.Direction;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class BlockQuadEmitterTest {
    @Test
    void clearGlassKeepsItsCanonicalLayerOnLoaderModelPaths() {
        assertEquals(
                "glass",
                BlockQuadEmitter.resolveCustomLayer("translucent", "glass"));
        assertEquals(
                "glass",
                BlockQuadEmitter.resolveCustomLayer("cutout", "glass"));
    }

    @Test
    void ordinaryCustomModelsKeepTheirReportedRenderLayer() {
        assertEquals(
                "cutout",
                BlockQuadEmitter.resolveCustomLayer("cutout", "solid"));
        assertEquals(
                "solid",
                BlockQuadEmitter.resolveCustomLayer(null, "solid"));
    }

    @Test
    void flamesWithSoftEdgedTexturesStayAlphaTested() {
        // A LabPBR fire sprite with partial-alpha texels reports the translucent layer.
        assertEquals(
                "cutout",
                BlockQuadEmitter.resolveCustomLayer("translucent", "cutout"));
        assertEquals(
                "cutout",
                BlockQuadEmitter.resolveCustomLayer("cutout", "cutout"));
        // A campfire's logs are opaque and stay solid.
        assertEquals(
                "solid",
                BlockQuadEmitter.resolveCustomLayer("solid", "cutout"));
    }

    @Test
    void ordinaryTranslucentQuadsStayTranslucent() {
        assertEquals(
                "translucent",
                BlockQuadEmitter.resolveCustomLayer("translucent", null));
    }

    /** Only the sides the stair closes completely hide the water it holds. */
    @Test
    void aStairHidesItsOwnWater() {
        VoxelShape stair = Shapes.or(Shapes.box(0, 0, 0, 1, 0.5, 1), Shapes.box(0, 0.5, 0, 0.5, 1, 1));
        assertTrue(BlockQuadEmitter.coveredByOwnBlock(stair, Direction.WEST));
        assertTrue(BlockQuadEmitter.coveredByOwnBlock(stair, Direction.DOWN));
        assertFalse(BlockQuadEmitter.coveredByOwnBlock(stair, Direction.EAST));
        assertFalse(BlockQuadEmitter.coveredByOwnBlock(stair, Direction.NORTH));
        assertFalse(BlockQuadEmitter.coveredByOwnBlock(null, Direction.WEST));
    }
}
