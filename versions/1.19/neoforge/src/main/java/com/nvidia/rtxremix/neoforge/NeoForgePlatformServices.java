/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

import com.nvidia.rtxremix.core.HostGraphicsIntegration;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.gl.MinecraftOpenGlGraphicsIntegration;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import net.neoforged.fml.ModList;
import net.neoforged.fml.jarcontents.JarContents;
import net.neoforged.fml.loading.FMLPaths;

/** NeoForge's implementation of the shared loader metadata boundary. */
public final class NeoForgePlatformServices
        implements MinecraftPlatform.Services {
    private static Path modRoot;
    @Override
    public Path gameDirectory() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public Path configDirectory() {
        return FMLPaths.CONFIGDIR.get();
    }

    /**
     * The root of the mod's own packaged contents. A packaged mod is one JAR,
     * opened once as a file system whose root is returned. A development run
     * loads from directories; the one that holds the packaged runtime payload is
     * the root, and otherwise the primary one.
     */
    @Override
    public synchronized Path modRoot() {
        if (modRoot != null) {
            return modRoot;
        }
        JarContents contents = ModList.get()
                .getModContainerById(RtxRemixNeoForge.MOD_ID)
                .orElseThrow()
                .getModInfo()
                .getOwningFile()
                .getFile()
                .getContents();
        Path primary = contents.getPrimaryPath();
        if (Files.isDirectory(primary)) {
            Path root = primary;
            for (Path candidate : contents.getContentRoots()) {
                if (Files.isDirectory(candidate.resolve("native"))) {
                    root = candidate;
                    break;
                }
            }
            modRoot = root;
            return root;
        }
        try {
            FileSystem jar = FileSystems.newFileSystem(primary);
            modRoot = jar.getPath("/");
            return modRoot;
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to open the mod JAR " + primary, e);
        }
    }

    @Override
    public String modVersion() {
        return ModList.get()
                .getModContainerById(RtxRemixNeoForge.MOD_ID)
                .orElseThrow()
                .getModInfo()
                .getVersion()
                .toString();
    }

    @Override
    public String loaderId() {
        return "neoforge";
    }

    @Override
    public String metadataResource() {
        return "META-INF/neoforge.mods.toml";
    }

    @Override
    public HostGraphicsIntegration createGraphicsIntegration() {
        return new MinecraftOpenGlGraphicsIntegration();
    }
}
