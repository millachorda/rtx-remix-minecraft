/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The on-disk horizon cache of one world and dimension: a palette file and one
 * {@link HorizonTileCodec} tile file per region-sized square, holding only
 * what has been read or seen. A few decoded tiles are kept in memory, least
 * recently used first out; changed tiles are written back on eviction and on
 * {@link #flush}, each through a temporary file and a move so a crash leaves
 * the previous tile.
 *
 * <p>The palette file starts with a random cache id that every tile repeats;
 * a tile written against another palette, or by another format version, is
 * ignored and overwritten, which is the whole invalidation story besides the
 * per-column stamps of {@link HorizonCachePolicy}.
 *
 * <p>With a null directory nothing is persisted. Synchronized; in practice
 * used from the horizon loader thread only.
 */
public final class HorizonCache {
    public static final String PALETTE_FILE = "palette.txt";
    static final String PALETTE_HEADER = "rtx-remix-horizon-palette";
    static final int PALETTE_VERSION = 1;
    static final int DEFAULT_MAX_TILES = 16;

    private final Path directory;
    private final int maxTiles;
    private final HorizonPalette states = new HorizonPalette();
    private final HorizonPalette biomes = new HorizonPalette();
    private final LinkedHashMap<Long, Tile> tiles = new LinkedHashMap<>(32, 0.75f, true);
    private String cacheId;
    private boolean paletteDirty;
    private int droppedTiles;

    private static final class Tile {
        final int tileX;
        final int tileZ;
        final Map<Integer, HorizonColumn> columns;
        boolean dirty;

        Tile(int tileX, int tileZ, Map<Integer, HorizonColumn> columns) {
            this.tileX = tileX;
            this.tileZ = tileZ;
            this.columns = columns;
        }
    }

    public HorizonCache(Path directory) {
        this(directory, DEFAULT_MAX_TILES);
    }

    HorizonCache(Path directory, int maxTiles) {
        this.directory = directory;
        this.maxTiles = Math.max(1, maxTiles);
    }

    /** Reads the palette, or starts a new cache if there is none or it is unreadable. */
    public synchronized void open() {
        cacheId = null;
        if (directory != null) {
            try {
                List<String> lines = Files.readAllLines(directory.resolve(PALETTE_FILE),
                        StandardCharsets.UTF_8);
                if (!lines.isEmpty()) {
                    String[] header = lines.get(0).split(" ");
                    if (header.length == 3 && header[0].equals(PALETTE_HEADER)
                            && header[1].equals(Integer.toString(PALETTE_VERSION))) {
                        List<String> stateNames = new ArrayList<>();
                        List<String> biomeNames = new ArrayList<>();
                        for (int i = 1; i < lines.size(); i++) {
                            String line = lines.get(i);
                            if (line.startsWith("s ")) stateNames.add(line.substring(2));
                            else if (line.startsWith("b ")) biomeNames.add(line.substring(2));
                        }
                        states.load(stateNames);
                        biomes.load(biomeNames);
                        cacheId = header[2];
                    }
                }
            } catch (NoSuchFileException absent) {
                // A new cache.
            } catch (IOException unreadable) {
                // Start over; every old tile becomes stale through the new id.
            }
        }
        if (cacheId == null) {
            cacheId = UUID.randomUUID().toString();
            states.load(List.of());
            biomes.load(List.of());
            paletteDirty = true;
        }
    }

    public HorizonPalette states() {
        return states;
    }

    public HorizonPalette biomes() {
        return biomes;
    }

    public synchronized String cacheId() {
        return cacheId;
    }

    /** Tiles found damaged, stale, or unwritable so far. */
    public synchronized int droppedTiles() {
        return droppedTiles;
    }

    public synchronized HorizonColumn get(int cx, int cz) {
        Tile tile = tile(HorizonTileCodec.tileOf(cx), HorizonTileCodec.tileOf(cz));
        return tile.columns.get(HorizonTileCodec.localIndex(cx, cz));
    }

    public synchronized void put(HorizonColumn column) {
        Tile tile = tile(HorizonTileCodec.tileOf(column.cx), HorizonTileCodec.tileOf(column.cz));
        tile.columns.put(HorizonTileCodec.localIndex(column.cx, column.cz), column);
        tile.dirty = true;
    }

    /** Writes the palette and every changed tile. */
    public synchronized void flush() {
        savePalette();
        for (Tile tile : tiles.values()) save(tile);
    }

    public synchronized boolean hasUnsavedChanges() {
        if (paletteDirty || !states.unsaved().isEmpty() || !biomes.unsaved().isEmpty()) return true;
        for (Tile tile : tiles.values()) {
            if (tile.dirty) return true;
        }
        return false;
    }

    /** Flushes and forgets the decoded tiles. */
    public synchronized void close() {
        flush();
        tiles.clear();
    }

    private Tile tile(int tileX, int tileZ) {
        long key = ((long) tileX << 32) | (tileZ & 0xFFFFFFFFL);
        Tile tile = tiles.get(key);
        if (tile != null) return tile;
        tile = new Tile(tileX, tileZ, load(tileX, tileZ));
        tiles.put(key, tile);
        evict();
        return tile;
    }

    private void evict() {
        Iterator<Map.Entry<Long, Tile>> it = tiles.entrySet().iterator();
        while (tiles.size() > maxTiles && it.hasNext()) {
            Tile eldest = it.next().getValue();
            if (eldest.dirty) {
                savePalette();
                save(eldest);
            }
            it.remove();
        }
    }

    private Map<Integer, HorizonColumn> load(int tileX, int tileZ) {
        if (directory == null) return new HashMap<>();
        Path file = tileFile(tileX, tileZ);
        try {
            byte[] data = Files.readAllBytes(file);
            HorizonTileCodec.Decoded decoded = HorizonTileCodec.decode(data, cacheId);
            if (decoded.stale || decoded.tileX != tileX || decoded.tileZ != tileZ) {
                droppedTiles++;
                return new HashMap<>();
            }
            return new HashMap<>(decoded.columns);
        } catch (NoSuchFileException absent) {
            return new HashMap<>();
        } catch (IOException damaged) {
            droppedTiles++;
            return new HashMap<>();
        }
    }

    private void save(Tile tile) {
        if (!tile.dirty) return;
        tile.dirty = false;
        if (directory == null) return;
        try {
            byte[] data = HorizonTileCodec.encode(cacheId, tile.tileX, tile.tileZ, tile.columns);
            writeAtomically(tileFile(tile.tileX, tile.tileZ), data);
        } catch (IOException failure) {
            droppedTiles++;
        }
    }

    private void savePalette() {
        boolean grown = !states.unsaved().isEmpty() || !biomes.unsaved().isEmpty();
        if (!paletteDirty && !grown) return;
        if (directory == null) {
            paletteDirty = false;
            states.markSaved();
            biomes.markSaved();
            return;
        }
        StringBuilder text = new StringBuilder();
        text.append(PALETTE_HEADER).append(' ').append(PALETTE_VERSION).append(' ')
                .append(cacheId).append('\n');
        for (String name : states.all()) text.append("s ").append(name).append('\n');
        for (String name : biomes.all()) text.append("b ").append(name).append('\n');
        try {
            writeAtomically(directory.resolve(PALETTE_FILE),
                    text.toString().getBytes(StandardCharsets.UTF_8));
            paletteDirty = false;
            states.markSaved();
            biomes.markSaved();
        } catch (IOException failure) {
            // Retried on the next flush; tiles written meanwhile still match by id.
        }
    }

    private Path tileFile(int tileX, int tileZ) {
        return directory.resolve("t." + tileX + "." + tileZ + ".bin");
    }

    private static void writeAtomically(Path target, byte[] data) throws IOException {
        Files.createDirectories(target.getParent());
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(temp, data);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException notAtomic) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
