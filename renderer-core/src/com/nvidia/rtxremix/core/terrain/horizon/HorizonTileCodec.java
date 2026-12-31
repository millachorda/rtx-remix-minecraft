/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/**
 * Binary form of one cache tile: the {@link HorizonColumn}s of a
 * {@value #TILE_CHUNKS}x{@value #TILE_CHUNKS} chunk square, aligned with
 * Minecraft's region files so one region's columns share a file.
 *
 * <p>Layout: an uncompressed header (magic, {@link #VERSION}, the cache id the
 * palette was written with, tile coordinates) followed by a deflated body: the
 * column count, then per column its local index, stamp, and the nine short
 * arrays. Version 2 added the block under the top and the canopy layer. A tile from another format version or another palette reads back as
 * {@link Decoded#stale}, a damaged one throws; the cache drops both.
 */
public final class HorizonTileCodec {
    public static final int TILE_SHIFT = 5;
    public static final int TILE_CHUNKS = 1 << TILE_SHIFT;
    public static final int MAGIC = 0x52524844; // "RRHD"
    public static final int VERSION = 2;

    private HorizonTileCodec() {
    }

    /** A decoded tile; {@code stale} when it belongs to another format or palette. */
    public static final class Decoded {
        public final boolean stale;
        public final int tileX;
        public final int tileZ;
        public final Map<Integer, HorizonColumn> columns;

        Decoded(boolean stale, int tileX, int tileZ, Map<Integer, HorizonColumn> columns) {
            this.stale = stale;
            this.tileX = tileX;
            this.tileZ = tileZ;
            this.columns = columns;
        }
    }

    public static int tileOf(int chunk) {
        return chunk >> TILE_SHIFT;
    }

    /** Index of a chunk inside its tile, {@code 0 .. TILE_CHUNKS^2 - 1}. */
    public static int localIndex(int cx, int cz) {
        return ((cz & (TILE_CHUNKS - 1)) << TILE_SHIFT) | (cx & (TILE_CHUNKS - 1));
    }

    public static byte[] encode(String cacheId, int tileX, int tileZ,
                                Map<Integer, HorizonColumn> columns) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(16 * 1024);
        DataOutputStream header = new DataOutputStream(bytes);
        header.writeInt(MAGIC);
        header.writeInt(VERSION);
        header.writeUTF(cacheId);
        header.writeInt(tileX);
        header.writeInt(tileZ);
        header.flush();
        Deflater deflater = new Deflater(Deflater.BEST_SPEED);
        try (DataOutputStream body = new DataOutputStream(
                new DeflaterOutputStream(bytes, deflater, 8192))) {
            Map<Integer, HorizonColumn> sorted = new TreeMap<>(columns);
            body.writeShort(sorted.size());
            for (Map.Entry<Integer, HorizonColumn> entry : sorted.entrySet()) {
                HorizonColumn column = entry.getValue();
                body.writeShort(entry.getKey());
                body.writeLong(column.stamp);
                writeShorts(body, column.topHeight);
                writeShorts(body, column.topState);
                writeShorts(body, column.floorHeight);
                writeShorts(body, column.floorState);
                writeShorts(body, column.biome);
                writeShorts(body, column.subState);
                writeShorts(body, column.canopyHeight);
                writeShorts(body, column.canopyState);
                writeShorts(body, column.canopyBottom);
            }
        } finally {
            deflater.end();
        }
        return bytes.toByteArray();
    }

    public static Decoded decode(byte[] data, String expectedCacheId) throws IOException {
        DataInputStream header = new DataInputStream(new ByteArrayInputStream(data));
        int magic = header.readInt();
        if (magic != MAGIC) throw new IOException("not a horizon tile");
        int version = header.readInt();
        if (version != VERSION) return new Decoded(true, 0, 0, Map.of());
        String cacheId = header.readUTF();
        int tileX = header.readInt();
        int tileZ = header.readInt();
        if (!cacheId.equals(expectedCacheId)) return new Decoded(true, tileX, tileZ, Map.of());
        int headerLength = data.length - header.available();
        Map<Integer, HorizonColumn> columns = new TreeMap<>();
        try (DataInputStream body = new DataInputStream(new InflaterInputStream(
                new ByteArrayInputStream(data, headerLength, data.length - headerLength)))) {
            int count = body.readUnsignedShort();
            if (count > TILE_CHUNKS * TILE_CHUNKS) throw new IOException("bad column count " + count);
            for (int i = 0; i < count; i++) {
                int index = body.readUnsignedShort();
                if (index >= TILE_CHUNKS * TILE_CHUNKS) throw new IOException("bad column index " + index);
                int cx = (tileX << TILE_SHIFT) | (index & (TILE_CHUNKS - 1));
                int cz = (tileZ << TILE_SHIFT) | (index >> TILE_SHIFT);
                HorizonColumn column = new HorizonColumn(cx, cz);
                column.stamp = body.readLong();
                readShorts(body, column.topHeight);
                readShorts(body, column.topState);
                readShorts(body, column.floorHeight);
                readShorts(body, column.floorState);
                readShorts(body, column.biome);
                readShorts(body, column.subState);
                readShorts(body, column.canopyHeight);
                readShorts(body, column.canopyState);
                readShorts(body, column.canopyBottom);
                columns.put(index, column);
            }
        } catch (EOFException truncated) {
            throw new IOException("truncated horizon tile", truncated);
        } catch (java.util.zip.ZipException damaged) {
            throw new IOException("damaged horizon tile", damaged);
        }
        return new Decoded(false, tileX, tileZ, columns);
    }

    private static void writeShorts(DataOutputStream out, short[] values) throws IOException {
        for (short value : values) out.writeShort(value);
    }

    private static void readShorts(DataInputStream in, short[] values) throws IOException {
        for (int i = 0; i < values.length; i++) values[i] = in.readShort();
    }
}
