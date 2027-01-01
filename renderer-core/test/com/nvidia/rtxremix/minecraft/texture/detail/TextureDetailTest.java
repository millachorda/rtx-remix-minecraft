/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TextureDetailTest {
    private static final Path NAMES = Path.of(
            "renderer-core/test/com/nvidia/rtxremix/minecraft/texture/detail/vanilla-textures.txt");
    private static final int SIZE = 16;
    private static final int SCALE = 4;

    @Test
    void everyVanillaCreatureAndArmourTextureHasItsOwnRule() throws IOException {
        DetailTable table = DetailTable.load();
        List<String> unknown = new ArrayList<>();
        int checked = 0;
        for (String name : Files.readAllLines(NAMES)) {
            if (name.startsWith("entity/") || name.startsWith("models/")) {
                checked++;
                DetailTable.Rule rule = table.rule(name);
                if (rule == null || rule.isFallback()) {
                    unknown.add(name);
                }
            }
        }
        assertTrue(checked > 900, "names read: " + checked);
        assertEquals(List.of(), unknown);
    }

    @Test
    void anUnknownModdedCreatureStillGetsAClass() throws IOException {
        DetailTable.Rule rule = DetailTable.load().rule("entity/strange_thing");

        assertTrue(rule.isFallback());
        assertTrue(!rule.isNone());
    }

    @Test
    void everyClassIsDeterministicAndKeepsColourAndCutout() throws IOException {
        DetailTable table = DetailTable.load();
        for (String name : List.of("entity/cow/cow", "entity/sheep/sheep_fur", "entity/chicken", "entity/fish/cod",
                "entity/zombie/zombie", "entity/iron_golem/iron_golem", "entity/villager/villager",
                "entity/creeper/creeper", "entity/skeleton/skeleton", "entity/slime/slime", "block/stone",
                "block/oak_planks", "block/oak_log", "block/dirt", "block/grass_block_top", "block/iron_block",
                "block/white_wool", "block/sand", "block/oak_leaves", "item/apple")) {
            DetailTable.Rule rule = table.rule(name);
            byte[] source = texture(name.hashCode());
            byte[] untouched = source.clone();

            DetailSynthesizer.Result first = synthesize(source, rule);
            DetailSynthesizer.Result second = synthesize(source, rule);

            assertArrayEquals(untouched, source, name);
            assertArrayEquals(first.albedo, second.albedo, name);
            assertArrayEquals(first.normal, second.normal, name);
            assertArrayEquals(first.roughness, second.roughness, name);
            double[] before = DetailSynthesizer.meanColor(source);
            double[] after = DetailSynthesizer.meanColor(first.albedo);
            for (int c = 0; c < 3; c++) {
                assertEquals(before[c], after[c], before[c] * 0.02, name + " channel " + c);
            }
            for (int i = 0; i < first.width * first.height; i++) {
                int texel = (i / first.width / SCALE) * SIZE + i % first.width / SCALE;
                assertEquals(source[texel * 4 + 3], first.albedo[i * 4 + 3], name + " alpha");
            }
        }
    }

    @Test
    void whiteAndBlackTexturesKeepTheirBrightness() throws IOException {
        DetailTable.Rule wool = DetailTable.load().rule("entity/sheep/sheep_fur");
        for (int value : new int[] {250, 128, 12}) {
            byte[] source = new byte[SIZE * SIZE * 4];
            for (int i = 0; i < source.length; i++) {
                source[i] = (byte) (i % 4 == 3 ? 255 : value);
            }
            double after = DetailSynthesizer.meanColor(synthesize(source, wool).albedo)[0];
            assertEquals(value, after, Math.max(1.0, value * 0.02));
        }
    }

    /** The step from the last column to the first is no larger than the steps inside the texture. */
    @Test
    void tilingBlocksHaveNoSeam() throws IOException {
        DetailTable table = DetailTable.load();
        byte[] flat = new byte[SIZE * SIZE * 4];
        java.util.Arrays.fill(flat, (byte) 0xFF);
        for (int i = 0; i < flat.length; i += 4) {
            flat[i] = flat[i + 1] = flat[i + 2] = (byte) 120;
        }
        for (String name : List.of("block/stone", "block/oak_planks", "block/dirt", "block/white_wool",
                "block/grass_block_top", "block/oak_log", "block/snow", "block/terracotta")) {
            DetailSynthesizer.Result made = synthesize(flat, table.rule(name));
            int w = made.width;
            double inside = 0;
            double seamX = 0;
            double seamY = 0;
            for (int y = 0; y < w; y++) {
                for (int x = 0; x < w; x++) {
                    inside += step(made, y * w + x, y * w + (x + 1) % w) + step(made, y * w + x, (y + 1) % w * w + x);
                }
                seamX += step(made, y * w + w - 1, y * w);
                seamY += step(made, (w - 1) * w + y, y);
            }
            inside /= 2.0 * w * w;
            assertTrue(seamX / w < inside * 1.8 + 2, name + " columns " + seamX / w + " inside " + inside);
            assertTrue(seamY / w < inside * 1.8 + 2, name + " rows " + seamY / w + " inside " + inside);
        }
    }

    @Test
    void normalsPointOutAndAlongTheReliefInTheDirectXConvention() throws IOException {
        DetailTable relief = DetailTable.parse(new StringReader(
                "{\"materials\":{\"eye\":{},\"r\":{\"relief\":2,\"tint\":0,\"soft\":0}},"
                        + "\"rules\":[{\"match\":[\"*\"],\"use\":\"r\"}]}"));
        byte[] source = new byte[SIZE * SIZE * 4];
        for (int i = 0; i < SIZE * SIZE; i++) {
            boolean raised = i % SIZE >= 5 && i % SIZE < 11 && i / SIZE >= 5 && i / SIZE < 11;
            for (int c = 0; c < 4; c++) {
                source[i * 4 + c] = (byte) (c == 3 || raised ? 255 : 0);
            }
        }
        DetailSynthesizer.Result made = synthesize(source, relief.rule("x"));
        int middle = 8 * SCALE;
        assertTrue(red(made, 5 * SCALE, middle) < 100, "left edge faces left");
        assertTrue(red(made, 11 * SCALE - 1, middle) > 156, "right edge faces right");
        assertTrue(green(made, middle, 5 * SCALE) < 100, "top edge faces up the texture");
        assertTrue(green(made, middle, 11 * SCALE - 1) > 156, "bottom edge faces down the texture");
    }

    @Test
    void eyesAreGlossy() throws IOException {
        byte[] face = new byte[SIZE * SIZE * 4];
        for (int i = 0; i < face.length; i += 4) {
            face[i] = (byte) 150;
            face[i + 1] = (byte) 110;
            face[i + 2] = (byte) 80;
            face[i + 3] = (byte) 255;
        }
        for (int x : new int[] {5, 10}) {
            int i = (7 * SIZE + x) * 4;
            face[i] = face[i + 1] = face[i + 2] = 0;
        }
        DetailSynthesizer.Result made = synthesize(face, DetailTable.load().rule("entity/wolf/wolf"));
        int eye = made.roughness[(7 * SCALE + 1) * made.width + 5 * SCALE + 1] & 0xFF;
        int fur = made.roughness[(12 * SCALE + 1) * made.width + 5 * SCALE + 1] & 0xFF;
        assertTrue(eye < 40, "eye roughness " + eye);
        assertTrue(fur > 130, "fur roughness " + fur);
    }

    @Test
    void anAtlasIsRefinedOnlyInsideItsRegions() throws IOException {
        byte[] atlas = texture(3);
        DetailTable.Rule rule = DetailTable.load().rule("block/stone");
        DetailSynthesizer.Result made = AtlasDetail.synthesize(atlas, SIZE, SIZE, SCALE,
                List.of(new AtlasDetail.Region("block/stone", 4, 4, 8, 8, 1, rule)));

        byte[] plain = AtlasDetail.enlarge(atlas, SIZE, SIZE, 4, SCALE);
        boolean refined = false;
        for (int i = 0; i < made.width * made.height; i++) {
            int x = i % made.width / SCALE;
            int y = i / made.width / SCALE;
            if (x >= 4 && x < 12 && y >= 4 && y < 12) {
                refined |= made.normal[i * 4] != (byte) 128;
            } else {
                assertEquals(plain[i * 4], made.albedo[i * 4]);
                assertEquals((byte) 128, made.normal[i * 4]);
            }
        }
        assertTrue(refined);
    }

    @Test
    void theBudgetHoldsForEveryCreatureAtOnceAndLowersDetailFirst() {
        DetailQueue<Integer> queue = new DetailQueue<>(TextureDetail.ENTITY_BUDGET);
        int first = queue.reserve(0, 64, 64, 8, false, 24);
        int last = first;
        for (int i = 1; i < 3000; i++) {
            int scale = queue.reserve(i, 64, 64, 8, false, 24);
            assertTrue(scale <= last, "detail only goes down");
            last = scale;
        }
        assertEquals(8, first);
        assertEquals(4, TextureDetail.blockScale(1024, 512).albedo, "Minecraft 1.21.1 without packs");
        assertEquals(2, TextureDetail.blockScale(4096, 2048).relief, "Minecraft 26.3 with NVIDIA's materials");
        assertTrue(last < 4);
        assertTrue(queue.reservedBytes() <= TextureDetail.ENTITY_BUDGET);
        assertEquals(first, queue.reserve(0, 64, 64, 8, false, 24), "a reload asks again and gets the same");
        for (int[] atlas : new int[][] {{1024, 512}, {1024, 1024}, {2048, 2048}, {4096, 4096}, {8192, 8192}}) {
            TextureDetail.BlockScale scale = TextureDetail.blockScale(atlas[0], atlas[1]);
            assertTrue(scale.addedBytes(atlas[0], atlas[1]) <= TextureDetail.BLOCK_BUDGET);
        }
        assertTrue(TextureDetail.BLOCK_BUDGET + TextureDetail.ENTITY_BUDGET <= 250L << 20);
    }

    @Test
    void theCacheReturnsWhatWasWrittenAndSurvivesADamagedFile(@TempDir Path folder) throws IOException {
        DetailCache cache = new DetailCache(folder);
        DetailSynthesizer.Result made = synthesize(texture(9), DetailTable.load().rule("block/iron_block"));
        UUID key = new UUID(1, 2);
        assertNull(cache.read(key));

        cache.write(key, made);
        DetailSynthesizer.Result read = cache.read(key);
        assertNotNull(read);
        assertArrayEquals(made.albedo, read.albedo);
        assertArrayEquals(made.normal, read.normal);
        assertArrayEquals(made.roughness, read.roughness);
        assertArrayEquals(made.metallic, read.metallic);

        Path file = folder.resolve(key + ".detail");
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length / 2));
        assertNull(cache.read(key));
    }

    @Test
    void theQueueFinishesOffTheCallingThreadAndDropsCancelledWork() throws Exception {
        DetailQueue<String> queue = new DetailQueue<>(1 << 30);
        List<AtlasDetail.Region> region = List.of(new AtlasDetail.Region(
                "block/stone", 0, 0, SIZE, SIZE, 1, DetailTable.load().rule("block/stone")));
        queue.request("a", texture(1), SIZE, SIZE, SCALE, region);
        String ready = null;
        for (int i = 0; i < 500 && ready == null; i++) {
            Thread.sleep(10);
            ready = queue.nextReady();
        }
        assertEquals("a", ready);
        assertEquals(SIZE * SCALE, queue.take("a").width);
        assertNull(queue.take("a"));

        queue.request("b", texture(2), SIZE, SIZE, SCALE, region);
        queue.cancel();
        Thread.sleep(200);
        assertNull(queue.nextReady());
        queue.close();
    }

    private static DetailSynthesizer.Result synthesize(byte[] source, DetailTable.Rule rule) {
        return DetailSynthesizer.synthesize(source, SIZE, SIZE, SCALE, 1, rule, 77);
    }

    /** Close colours with some darker texels and a cut-out corner. */
    private static byte[] texture(int seed) {
        byte[] rgba = new byte[SIZE * SIZE * 4];
        java.util.Random random = new java.util.Random(seed);
        for (int i = 0; i < SIZE * SIZE; i++) {
            int shade = random.nextInt(60);
            rgba[i * 4] = (byte) (170 - shade);
            rgba[i * 4 + 1] = (byte) (140 - shade);
            rgba[i * 4 + 2] = (byte) (110 - shade);
            rgba[i * 4 + 3] = (byte) (i % SIZE < 3 && i / SIZE < 3 ? 0 : 255);
        }
        return rgba;
    }

    private static double step(DetailSynthesizer.Result made, int a, int b) {
        return Math.abs((made.albedo[a * 4] & 0xFF) - (made.albedo[b * 4] & 0xFF))
                + Math.abs((made.normal[a * 4] & 0xFF) - (made.normal[b * 4] & 0xFF))
                + Math.abs((made.normal[a * 4 + 1] & 0xFF) - (made.normal[b * 4 + 1] & 0xFF));
    }

    private static int red(DetailSynthesizer.Result made, int x, int y) {
        return made.normal[(y * made.width + x) * 4] & 0xFF;
    }

    private static int green(DetailSynthesizer.Result made, int x, int y) {
        return made.normal[(y * made.width + x) * 4 + 1] & 0xFF;
    }
}
