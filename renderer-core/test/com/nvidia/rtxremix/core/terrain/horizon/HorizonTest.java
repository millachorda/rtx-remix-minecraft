/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The pure parts of the extended horizon: tile codec, rings, and cache invalidation. */
class HorizonTest {

    @TempDir
    Path dir;

    private static HorizonColumn column(int cx, int cz, int seed) {
        HorizonColumn column = new HorizonColumn(cx, cz);
        column.stamp = 1000L + seed;
        for (int i = 0; i < HorizonColumn.CELLS; i++) {
            column.topHeight[i] = (short) (60 + (i + seed) % 7);
            column.topState[i] = (short) (seed % 3);
            column.biome[i] = (short) (i % 2);
        }
        column.floorHeight[5] = 40;
        column.floorState[5] = 2;
        column.subState[6] = 1;
        column.canopyHeight[7] = 80;
        column.canopyState[7] = 2;
        column.canopyBottom[7] = 77;
        return column;
    }

    // --- codec ---

    @Test
    void tileRoundTrips() throws IOException {
        Map<Integer, HorizonColumn> columns = new TreeMap<>();
        HorizonColumn a = column(-33, 7, 1);
        HorizonColumn b = column(-1, 31, 2);
        columns.put(HorizonTileCodec.localIndex(a.cx, a.cz), a);
        columns.put(HorizonTileCodec.localIndex(b.cx, b.cz), b);
        int tileX = HorizonTileCodec.tileOf(-33);
        assertEquals(HorizonTileCodec.tileOf(-1) - 1, tileX);

        byte[] bytes = HorizonTileCodec.encode("id", -2, 0, Map.of(
                HorizonTileCodec.localIndex(a.cx, a.cz), a));
        HorizonTileCodec.Decoded decoded = HorizonTileCodec.decode(bytes, "id");
        assertFalse(decoded.stale);
        HorizonColumn back = decoded.columns.get(HorizonTileCodec.localIndex(a.cx, a.cz));
        assertEquals(a.cx, back.cx);
        assertEquals(a.cz, back.cz);
        assertEquals(a.stamp, back.stamp);
        assertTrue(a.sameSurface(back));
        assertArrayEquals(a.floorHeight, back.floorHeight);
        assertArrayEquals(a.subState, back.subState);
        assertArrayEquals(a.canopyHeight, back.canopyHeight);
        assertArrayEquals(a.canopyState, back.canopyState);
        assertArrayEquals(a.canopyBottom, back.canopyBottom);
        assertEquals(HorizonColumn.NO_STATE, back.subState[0]);
        assertEquals(HorizonColumn.NO_SURFACE, back.canopyHeight[0]);
    }

    @Test
    void tileFromBeforeCanopyIsStaleNotFatal() throws IOException {
        byte[] bytes = HorizonTileCodec.encode("id", 0, 0, Map.of(0, column(0, 0, 0)));
        bytes[7] = 1; // a version 1 tile, written without the canopy arrays
        assertTrue(HorizonTileCodec.VERSION > 1);
        assertTrue(HorizonTileCodec.decode(bytes, "id").stale);
    }

    @Test
    void tileFromAnotherPaletteOrVersionIsStale() throws IOException {
        byte[] bytes = HorizonTileCodec.encode("id", 0, 0, Map.of(0, column(0, 0, 0)));
        assertTrue(HorizonTileCodec.decode(bytes, "other").stale);
        bytes[7] = 99; // version, big-endian int at offset 4
        assertTrue(HorizonTileCodec.decode(bytes, "id").stale);
    }

    @Test
    void damagedTileThrows() throws IOException {
        byte[] bytes = HorizonTileCodec.encode("id", 0, 0, Map.of(0, column(0, 0, 0)));
        byte[] truncated = java.util.Arrays.copyOf(bytes, bytes.length / 2);
        assertThrows(IOException.class, () -> HorizonTileCodec.decode(truncated, "id"));
        bytes[0] = 0;
        assertThrows(IOException.class, () -> HorizonTileCodec.decode(bytes, "id"));
    }

    // --- rings ---

    @Test
    void ringCursorVisitsEachColumnOnceNearestFirst() {
        HorizonRings.RingCursor cursor = new HorizonRings.RingCursor();
        cursor.reset(10, -4, 2, 5);
        Set<Long> seen = new HashSet<>();
        int lastDistance = 0;
        while (cursor.next()) {
            int distance = HorizonRings.distance(cursor.cx(), cursor.cz(), 10, -4);
            assertTrue(distance >= lastDistance, "nearest ring first");
            assertTrue(distance >= 2 && distance <= 5);
            assertTrue(seen.add(((long) cursor.cx() << 32) | (cursor.cz() & 0xFFFFFFFFL)));
            lastDistance = distance;
        }
        assertEquals(11 * 11 - 3 * 3, seen.size());

        cursor.reset(0, 0, 0, 1);
        int count = 0;
        while (cursor.next()) count++;
        assertEquals(9, count);
    }

    @Test
    void radiusAndDownsample() {
        assertEquals(0, HorizonRings.effectiveRadius(0, 32));
        assertEquals(32, HorizonRings.effectiveRadius(16, 32), "never inside the render distance");
        assertEquals(64, HorizonRings.effectiveRadius(64, 32));
        assertEquals(128, HorizonRings.effectiveRadius(500, 32));

        assertEquals(30, HorizonRings.innerDistance(32, 8), "prepared a little inside");
        assertEquals(17, HorizonRings.innerDistance(16, 16), "without a far zone, the first unloaded ring");
        assertTrue(HorizonRings.wanted(40, 30, 64));
        assertFalse(HorizonRings.wanted(29, 30, 64));
        assertFalse(HorizonRings.released(65, 30, 64), "one chunk of hysteresis");
        assertTrue(HorizonRings.released(66, 30, 64));
        assertTrue(HorizonRings.released(40, 30, 0));

        assertEquals(1, HorizonRings.downsample(40, 8));
        assertEquals(2, HorizonRings.downsample(41, 8));
        assertEquals(2, HorizonRings.downsample(72, 8));
        assertEquals(4, HorizonRings.downsample(73, 8));
    }

    // --- cache ---

    @Test
    void cachePersistsAcrossSessions() {
        HorizonCache cache = new HorizonCache(dir, 2);
        cache.open();
        int stone = cache.states().id("minecraft:stone");
        HorizonColumn column = column(100, -100, 0);
        column.topState[0] = (short) stone;
        cache.put(column);
        // Evictions through other tiles write it back too.
        cache.put(column(1000, 0, 1));
        cache.put(column(2000, 0, 2));
        cache.close();

        HorizonCache reopened = new HorizonCache(dir, 2);
        reopened.open();
        assertEquals("minecraft:stone", reopened.states().name(stone));
        HorizonColumn back = reopened.get(100, -100);
        assertNotNull(back);
        assertTrue(column.sameSurface(back));
        assertNull(reopened.get(101, -100));
        assertEquals(0, reopened.droppedTiles());
    }

    @Test
    void newPaletteInvalidatesOldTiles() throws IOException {
        HorizonCache cache = new HorizonCache(dir);
        cache.open();
        cache.put(column(0, 0, 0));
        cache.close();

        Files.delete(dir.resolve(HorizonCache.PALETTE_FILE));
        HorizonCache fresh = new HorizonCache(dir);
        fresh.open();
        assertNull(fresh.get(0, 0), "ids of a lost palette mean nothing");
        assertEquals(1, fresh.droppedTiles());
    }

    @Test
    void damagedTileIsDroppedNotFatal() throws IOException {
        HorizonCache cache = new HorizonCache(dir);
        cache.open();
        cache.put(column(0, 0, 0));
        cache.close();
        Files.write(dir.resolve("t.0.0.bin"), new byte[] {1, 2, 3});
        HorizonCache reopened = new HorizonCache(dir);
        reopened.open();
        assertNull(reopened.get(0, 0));
        assertEquals(1, reopened.droppedTiles());
    }

    @Test
    void stalenessFollowsTheSourceStamp() {
        assertTrue(HorizonCachePolicy.isStale(1000L, 2000L));
        assertFalse(HorizonCachePolicy.isStale(2000L, 2000L));
        assertFalse(HorizonCachePolicy.isStale(3000L, 2000L), "a newer client sample wins");
        assertFalse(HorizonCachePolicy.isStale(1000L, HorizonCachePolicy.UNKNOWN),
                "multiplayer keeps what was seen");
    }

    @Test
    void storeAnswersFromCacheThenRereadsStaleColumns() throws Exception {
        HorizonCache seed = new HorizonCache(dir);
        seed.open();
        HorizonColumn old = column(3, 4, 0);
        old.stamp = 10L;
        seed.put(old);
        seed.close();

        HorizonColumn fresh = column(3, 4, 5);
        fresh.stamp = 20L;
        FakeSource source = new FakeSource(dir, 20L, fresh);
        HorizonStore store = new HorizonStore(source, failure -> { throw new AssertionError(failure); });
        try {
            store.request(3, 4);
            HorizonStore.Result first = await(store);
            HorizonStore.Result second = await(store);
            assertTrue(old.sameSurface(first.column), "cache first");
            assertTrue(fresh.sameSurface(second.column), "then the newer saved chunk");
            assertEquals(1, store.cacheHits());
            assertEquals(1, store.storageReads());

            store.request(9, 9);
            HorizonStore.Result missing = await(store);
            assertNull(missing.column);
        } finally {
            store.close();
        }
    }

    private static HorizonStore.Result await(HorizonStore store) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            HorizonStore.Result result = store.poll();
            if (result != null) return result;
            Thread.sleep(5);
        }
        throw new AssertionError("no result");
    }

    private static final class FakeSource implements HorizonSource {
        private final Path dir;
        private final long stamp;
        private final HorizonColumn column;

        FakeSource(Path dir, long stamp, HorizonColumn column) {
            this.dir = dir;
            this.stamp = stamp;
            this.column = column;
        }

        @Override public Path cacheDirectory() { return dir; }
        @Override public boolean canReadStorage() { return true; }
        @Override public long storageStamp(int cx, int cz) { return stamp; }

        @Override
        public HorizonColumn readStorage(int cx, int cz, HorizonPalette states, HorizonPalette biomes) {
            return cx == column.cx && cz == column.cz ? column : null;
        }

        @Override
        public HorizonColumn sampleLoaded(int cx, int cz, HorizonPalette states, HorizonPalette biomes) {
            return null;
        }

        @Override
        public HorizonLook look(String stateName, String biomeName) {
            return null;
        }
    }

    @Test
    void coveredRadiusStopsAtTheFirstRingWithMoreThanAnEighthMissing() {
        int[] missing = new int[65];
        assertEquals(64, HorizonRings.coveredRadius(missing, 64), "a whole horizon fades at its radius");
        missing[10] = 10; // exactly an eighth of ring 10's 80 columns: scattered holes
        missing[20] = 3;
        assertEquals(64, HorizonRings.coveredRadius(missing, 64));
        missing[40] = 41; // a quadrant of the known world ends here
        missing[50] = 400;
        assertEquals(40, HorizonRings.coveredRadius(missing, 64));
        assertEquals(32, HorizonRings.coveredRadius(missing, 32), "never past the radius");
        assertEquals(64, HorizonRings.coveredRadius(new int[3], 64), "uncounted rings are whole");
        assertEquals(0, HorizonRings.coveredRadius(missing, 0), "off");
    }
}
