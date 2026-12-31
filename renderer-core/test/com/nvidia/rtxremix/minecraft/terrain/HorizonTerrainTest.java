/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.nvidia.rtxremix.core.terrain.TerrainCategory;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonColumn;
import com.nvidia.rtxremix.core.terrain.horizon.HorizonLook;
import org.junit.jupiter.api.Test;

class HorizonTerrainTest {

    private static final HorizonLook GRASS =
            new HorizonLook("solid", TerrainCategory.SOLID, -1, 0, 0, 0f, 0f, 1f, 1f);
    private static final HorizonLook WATER =
            new HorizonLook("water", TerrainCategory.TRANSLUCENT, -1, 0, 0, 0f, 0f, 0.25f, 0.25f);

    @Test
    void layersCarryTopsAndBedsUnderWaterOnly() {
        HorizonColumn data = new HorizonColumn(0, 0);
        data.topHeight[0] = 70;
        data.topState[0] = 0;
        data.topHeight[1] = 63;
        data.topState[1] = 1;
        data.floorHeight[1] = 50;
        data.floorState[1] = 0;
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        HorizonTerrain.fillLayers(data, (state, biome) -> state == 1 ? WATER : GRASS, layers);
        LodColumnBuilder.Layer top = layers.top;
        LodColumnBuilder.Layer floor = layers.floor;

        assertEquals(70, top.blockHeight(0));
        assertEquals("solid", top.bucket[0]);
        assertEquals(63, top.blockHeight(1));
        assertEquals(TerrainCategory.TRANSLUCENT, top.category[1]);
        assertEquals(50, floor.blockHeight(1));
        assertFalse(floor.present(0), "no bed under land");
        assertFalse(top.present(2), "no surface, nothing drawn");
    }

    private static final HorizonLook GRASS_SIDE =
            new HorizonLook("grass_side", TerrainCategory.SOLID, -1, 0, 0, 0f, 0f, 1f, 1f);
    private static final HorizonLook DIRT =
            new HorizonLook("dirt", TerrainCategory.SOLID, -1, 0, 0, 0f, 0f, 1f, 1f);
    private static final HorizonLook LEAVES =
            new HorizonLook("leaves", TerrainCategory.CUTOUT, -1, 0, 0, 0f, 0f, 1f, 1f);

    @Test
    void layersCarrySideSubsurfaceAndCanopyLooks() {
        HorizonColumn data = new HorizonColumn(0, 0);
        data.topHeight[0] = 70;
        data.topState[0] = 0;
        data.subState[0] = 2;
        data.canopyHeight[0] = 76;
        data.canopyState[0] = 3;
        data.canopyBottom[0] = 73;
        data.topHeight[1] = 63;
        data.topState[1] = 1;
        data.subState[1] = HorizonColumn.NO_STATE;
        data.topHeight[2] = 70;
        data.topState[2] = 0;
        data.canopyHeight[2] = 69; // below the ground: never drawn
        data.canopyState[2] = 3;
        LodColumnBuilder.Layers layers = new LodColumnBuilder.Layers();
        HorizonTerrain.fillLayers(data, new HorizonTerrain.Looks() {
            @Override
            public HorizonLook look(int state, int biome) {
                return switch (state) {
                    case 1 -> WATER;
                    case 2 -> DIRT;
                    case 3 -> LEAVES;
                    default -> GRASS;
                };
            }

            @Override
            public HorizonLook sideLook(int state, int biome) {
                return state == 0 ? GRASS_SIDE : look(state, biome);
            }
        }, layers);

        assertEquals("solid", layers.top.bucket[0]);
        assertEquals("grass_side", layers.side.bucket[0], "skirts show the top block's side");
        assertEquals("dirt", layers.subsurface.bucket[0], "and the block under it below that");
        assertEquals(76, layers.canopy.blockHeight(0));
        assertEquals("leaves", layers.canopy.bucket[0]);
        assertEquals(73, layers.canopyBottom[0]);
        assertFalse(layers.side.present(1), "water skirts in its own look");
        assertFalse(layers.subsurface.present(1));
        assertFalse(layers.canopy.present(2));
    }

    @Test
    void edgesTakeTheNeighbourCellsThatTouch() {
        int[] heights = new int[256];
        for (int i = 0; i < 256; i++) heights[i] = i;
        assertEquals(15 * 16, HorizonTerrain.edge(heights, 0)[0], "north: neighbour's z = 15 row");
        assertEquals(3, HorizonTerrain.edge(heights, 1)[3], "south: neighbour's z = 0 row");
        assertEquals(2 * 16 + 15, HorizonTerrain.edge(heights, 2)[2], "west: neighbour's x = 15");
        assertEquals(4 * 16, HorizonTerrain.edge(heights, 3)[4], "east: neighbour's x = 0");
    }
}
