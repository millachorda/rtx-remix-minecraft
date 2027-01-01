/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.asset;

import com.nvidia.rtxremix.RemixAPI;
import com.nvidia.rtxremix.minecraft.util.DirectBufferPool;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hands textures to the runtime as files that already hold their mips, on GPUs where the mips it builds itself are
 * wrong: on AMD they are all zeros, so a surface past a few blocks turns into a black mirror. See {@link MipmappedDds}.
 *
 * <p>Off until {@link #start}. The runtime loads a file some frames after the call that names it, and an update
 * before then is lost, so a texture that is rewritten while it is in use stays in memory
 * ({@link RemixTexture#keepInMemory}). A later update rewrites the first level only, and the smaller ones keep what
 * the file held: an animated sprite shows its first frame from afar.
 *
 * <p>Render thread only.
 */
public final class MipmappedTextureFiles {
    /** {@code true} or {@code false} overrides the choice made from the GPU. */
    public static final String PROPERTY = "rtxremix.mipmappedTextureFiles";

    private static final Logger LOGGER = LoggerFactory.getLogger(MipmappedTextureFiles.class);
    private static Path directory;
    private static int nextFile;

    private MipmappedTextureFiles() {
    }

    /** Whether textures should go through files, given that the GPU's generated mips are or are not usable. */
    static boolean wanted(String property, boolean experimentalGpu) {
        return property == null || property.isBlank() ? experimentalGpu : Boolean.parseBoolean(property.strip());
    }

    /**
     * Decides for the session, before any texture exists.
     *
     * @param cache           a folder of this class's own; files an earlier session left in it are deleted
     * @param experimentalGpu whether Remix runs on an AMD or Intel GPU
     */
    public static void start(Path cache, boolean experimentalGpu) {
        directory = null;
        if (!wanted(System.getProperty(PROPERTY), experimentalGpu)) {
            return;
        }
        try {
            Files.createDirectories(cache);
            try (DirectoryStream<Path> old = Files.newDirectoryStream(cache, "*.dds")) {
                for (Path file : old) {
                    Files.deleteIfExists(file);
                }
            }
            directory = cache.toAbsolutePath();
            LOGGER.info("Textures reach the runtime as files with their own mips, in {}", directory);
        } catch (IOException e) {
            LOGGER.warn("Cannot prepare {}; distant surfaces may lose their textures on this GPU", cache, e);
        }
    }

    /** Whether a texture of this kind goes through a file. A single texel has no mips to lose. */
    public static boolean handles(int width, int height, int format, int purpose) {
        return directory != null && (width > 1 || height > 1) && MipmappedDds.supports(format, purpose);
    }

    /** Creates the texture from a file, or returns 0 when the file could not be written. */
    static long create(RemixAPI api, ByteBuffer pixels, int width, int height, int format, int purpose) {
        Path path = directory.resolve(nextFile++ + ".dds");
        ByteBuffer file = DirectBufferPool.acquire(MipmappedDds.fileBytes(width, height, format, purpose));
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            MipmappedDds.encode(pixels, width, height, format, purpose, file);
            while (file.hasRemaining()) {
                channel.write(file);
            }
        } catch (IOException e) {
            LOGGER.warn("Cannot write {}; the texture will have no usable mips", path, e);
            return 0L;
        } finally {
            DirectBufferPool.release(file);
        }
        return api.createTextureFromFile(path.toString());
    }
}
