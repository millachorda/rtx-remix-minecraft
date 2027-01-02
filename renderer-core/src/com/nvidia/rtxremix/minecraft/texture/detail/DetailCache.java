/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Generated textures kept in the game folder, one file each, named by a hash of everything they are made from. A
 * file that cannot be read is generated again. Worker threads only.
 */
final class DetailCache {
    private static final Logger LOGGER = LoggerFactory.getLogger(DetailCache.class);
    private static final String SUFFIX = ".detail";
    private static final long MAX_BYTES = 256L * 1024 * 1024;
    private static final int MAX_SIDE = 16384;

    private final Path folder;

    DetailCache(Path folder) {
        this.folder = folder;
    }

    /** Reads an entry, or returns null when there is none. */
    DetailSynthesizer.Result read(UUID key) {
        Path file = file(key);
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new InflaterInputStream(Files.newInputStream(file)), 1 << 16))) {
            int width = in.readInt();
            int height = in.readInt();
            boolean metallic = in.readBoolean();
            if (width < 1 || height < 1 || width > MAX_SIDE || height > MAX_SIDE) {
                throw new IOException("bad size " + width + "x" + height);
            }
            int pixels = width * height;
            DetailSynthesizer.Result result = new DetailSynthesizer.Result(width, height,
                    bytes(in, pixels * 4), bytes(in, pixels * 4), bytes(in, pixels),
                    metallic ? bytes(in, pixels) : null);
            // The trim drops the files unused for longest.
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis()));
            return result;
        } catch (IOException e) {
            LOGGER.debug("Generating {} again: {}", file, e.toString());
            return null;
        }
    }

    private static byte[] bytes(DataInputStream in, int count) throws IOException {
        byte[] data = new byte[count];
        in.readFully(data);
        return data;
    }

    void write(UUID key, DetailSynthesizer.Result result) {
        Path file = file(key);
        Path partial = null;
        try {
            Files.createDirectories(folder);
            partial = Files.createTempFile(folder, "partial", ".tmp");
            Deflater fast = new Deflater(Deflater.BEST_SPEED);
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                    new DeflaterOutputStream(Files.newOutputStream(partial), fast), 1 << 16))) {
                out.writeInt(result.width);
                out.writeInt(result.height);
                out.writeBoolean(result.metallic != null);
                out.write(result.albedo);
                out.write(result.normal);
                out.write(result.roughness);
                if (result.metallic != null) {
                    out.write(result.metallic);
                }
            } finally {
                fast.end();
            }
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.debug("Could not keep {}: {}", file, e.toString());
            if (partial != null) {
                partial.toFile().delete();
            }
        }
    }

    /** Deletes the files unused for longest until the rest fit, and what a closed game left half written. */
    void trim() {
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (Stream<Path> listing = Files.list(folder)) {
            List<Path> files = new ArrayList<>();
            for (Path path : listing.collect(Collectors.toList())) {
                if (path.toString().endsWith(SUFFIX)) {
                    files.add(path);
                } else if (path.toString().endsWith(".tmp")
                        && path.toFile().lastModified() < System.currentTimeMillis() - 3_600_000L) {
                    Files.deleteIfExists(path);
                }
            }
            // Read once: reading an entry touches its file, and a date that changes mid-sort makes the sort throw.
            Map<Path, Long> used = new HashMap<>();
            files.forEach(path -> used.put(path, path.toFile().lastModified()));
            files.sort(Comparator.comparing((Path path) -> used.get(path)).reversed());
            long total = 0;
            for (Path path : files) {
                total += path.toFile().length();
                if (total > MAX_BYTES) {
                    Files.deleteIfExists(path);
                }
            }
        } catch (IOException e) {
            LOGGER.debug("Could not trim {}: {}", folder, e.toString());
        }
    }

    private Path file(UUID key) {
        return folder.resolve(key + SUFFIX);
    }
}
