/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.AnimationData;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.SpriteData;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.SpriteEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BlockIconTilesTest {
    private static final int T = BlockIconTiles.CELL;

    /** A 2x2 sprite at the left of a 4x2 atlas and another at the right. */
    private final BlockIconTiles tiles = new BlockIconTiles(List.of(sprite("left", 0, null), sprite("right", 2,
            new AnimationData(new int[] {0}, new int[] {1}))));

    private static SpriteEntry sprite(String name, int x, AnimationData animation) {
        return new SpriteEntry(new SpriteData(name, name, x / 4f, 0f, (x + 2) / 4f, 1f, x, 0, 2, 2, null, animation));
    }

    private static int at(int tile, int x, int y) {
        return (y * 2 * T + tile * T + x) * 4;
    }

    private static byte[] filled(int texels, int... rgba) {
        byte[] out = new byte[texels * rgba.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) rgba[i % rgba.length];
        }
        return out;
    }

    private static int[] rgba(byte[] texels, int at) {
        return new int[] {texels[at] & 0xFF, texels[at + 1] & 0xFF, texels[at + 2] & 0xFF, texels[at + 3] & 0xFF};
    }

    @Test
    void everySpriteKeepsItsOwnTexelsAndBounds() {
        byte[] albedo = filled(8, 10, 20, 30, 255);
        albedo[2 * 4] = (byte) 200;
        tiles.read("atlas_albedo", albedo, 4, 1);

        assertArrayEquals(new int[] {10, 20, 30, 0}, rgba(tiles.colour(), at(0, T - 1, 0)));
        assertArrayEquals(new int[] {200, 20, 30, 0}, rgba(tiles.colour(), at(1, 0, 0)));
        assertArrayEquals(new int[] {200, 20, 30, 0}, rgba(tiles.colour(), at(1, T / 2 - 1, T / 2 - 1)));
        assertArrayEquals(new int[] {10, 20, 30, 0}, rgba(tiles.colour(), at(1, T / 2, 0)));
        assertArrayEquals(new byte[] {0, 0, 0, 0, 2, 0, 2, 0, 0, 0, 1, 0, 2, 0, 0, 0, 2, 0, 2, 0, 1, 0, 1, 0},
                Arrays.copyOf(tiles.table(), 24));
        assertEquals(1, tiles.tile("right"));
        assertEquals(-1, tiles.tile("missing"));
        assertFalse(tiles.isAnimated(0));
        assertTrue(tiles.isAnimated(1));
    }

    @Test
    void positionsReachPastOneByte() {
        SpriteEntry far = new SpriteEntry(new SpriteData("far", "far", 0f, 0f, 1f, 1f, 4000, 300, 64, 64, null, null));

        assertArrayEquals(new byte[] {(byte) 0xA0, 0x0F, 0x2C, 0x01, 64, 0, 64, 0, 0, 0, 2, 0},
                Arrays.copyOf(new BlockIconTiles(List.of(far)).table(), 12));
    }

    /** As with the materials pack: 545 sprites of 64 texels among 1326. */
    @Test
    void fineSpritesGetFourCellsAndNoTilesOverlap() {
        List<SpriteEntry> sprites = new ArrayList<>();
        for (int i = 0; i < 1326; i++) {
            int size = i * 545 / 1326 != (i + 1) * 545 / 1326 ? 64 : 16;
            sprites.add(new SpriteEntry(new SpriteData(i, "s" + i, 0f, 0f, 1f, 1f, 0, 0, size, size, null, null)));
        }
        BlockIconTiles mixed = new BlockIconTiles(sprites);
        byte[] table = mixed.table();
        Set<Integer> used = new HashSet<>();
        for (int i = 0; i < sprites.size(); i++) {
            int size = table[i * 12 + 10];
            assertEquals(table[i * 12 + 4] == 64 ? 2 : 1, size);
            for (int cell = 0; cell < size * size; cell++) {
                int x = (table[i * 12 + 8] & 0xFF) + cell % size;
                int y = (table[i * 12 + 9] & 0xFF) + cell / size;
                assertTrue(x * T < mixed.width() && y * T < mixed.height());
                assertTrue(used.add(y * 1000 + x), "two tiles share a cell");
            }
        }
        assertTrue(mixed.width() * mixed.height() * 8L < 25L << 20, mixed.width() + "x" + mixed.height());
    }

    @Test
    void tooManyFineSpritesGetOneCellEach() {
        assertEquals(1, new BlockIconTiles(wide(2000, "block/a")).table()[10]);
    }

    @Test
    void flatItemSpritesTakeNoTile() {
        BlockIconTiles mixed = new BlockIconTiles(List.of(wide(1, "item/apple").get(0), wide(1, "block/stone").get(0)));

        assertEquals(-1, mixed.tile("minecraft:item/apple"));
        assertEquals(0, mixed.tile("minecraft:block/stone"));
        assertEquals(2 * T, mixed.height());
    }

    private static List<SpriteEntry> wide(int count, String path) {
        String name = "minecraft:" + path;
        return Collections.nCopies(count,
                new SpriteEntry(new SpriteData(name, name, 0f, 0f, 1f, 1f, 0, 0, 64, 64, null, null)));
    }

    /** A flat normal must stay exactly flat, or every plain icon would differ from Minecraft's. */
    @Test
    void aTextureNothingContributesToIsFlatAndRough() {
        assertArrayEquals(new int[] {128, 128, 180, 0}, rgba(tiles.surface(), at(0, 3, 3)));
        tiles.read("atlas_normal", filled(8, 128, 128, 255, 255), 4, 1);
        assertArrayEquals(new int[] {128, 128, 180, 0}, rgba(tiles.surface(), at(0, 3, 3)));
    }

    @Test
    void finerTexturesAreAveragedWithoutTheColourOfClearTexels() {
        int scale = T;
        byte[] albedo = filled(8 * scale * scale, 0, 0, 0, 0);
        byte[] roughness = new byte[8 * scale * scale];
        for (int i = 0; i < roughness.length; i += 2) {
            albedo[i * 4] = (byte) 100;
            albedo[i * 4 + 3] = (byte) 255;
            roughness[i] = (byte) 100;
        }
        tiles.read("atlas_albedo", albedo, 4 * scale, scale);
        tiles.read("atlas_roughness", roughness, 4 * scale, scale);

        assertEquals(100, tiles.colour()[at(0, 5, 5)] & 0xFF);
        assertEquals(50, tiles.surface()[at(0, 5, 5) + 2] & 0xFF);
    }

    @Test
    void glowIsTheEmissiveShareOfTheAlbedo() {
        tiles.read("atlas_albedo", filled(8, 200, 100, 0, 255), 4, 1);
        tiles.read("atlas_metallic", filled(8, 255), 4, 1);
        tiles.read("atlas_emissive", filled(8, 100, 50, 0, 255), 4, 1);

        assertEquals(127, tiles.colour()[at(0, 0, 0) + 3] & 0xFF);
        assertEquals(255, tiles.surface()[at(0, 0, 0) + 3] & 0xFF);
        tiles.release();
        assertNull(tiles.colour());
    }
}
