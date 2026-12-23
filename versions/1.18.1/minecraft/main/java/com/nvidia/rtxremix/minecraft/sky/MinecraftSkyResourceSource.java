/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sky;

import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.MoonPhase;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;

/** Minecraft resource adapter for the canonical sky scene. */
public final class MinecraftSkyResourceSource implements SkyResourceSource {
    private static final Identifier SUN =
            Identifier.withDefaultNamespace("textures/environment/celestial/sun.png");
    /** One texture per phase, stitched by vanilla into its celestial atlas. */
    private static final String MOON_PHASE_DIRECTORY =
            "textures/environment/celestial/moon/";
    /** The canonical sky reads the moon as a sheet of four columns by two rows. */
    private static final int MOON_SHEET_COLUMNS = 4;
    private static final int MOON_SHEET_ROWS = 2;
    private static final String OVERCAST_TEXTURE =
            "textures/overcast_thunderstorm_bc6u.dds";

    @Override
    public String overcastTexturePath() {
        return MinecraftPlatform.services().gameDirectory()
                .resolve(OVERCAST_TEXTURE)
                .toString();
    }

    @Override
    public Image loadSunTexture() throws IOException {
        return load(SUN);
    }

    /**
     * Assembles the per-phase moon textures into the phase sheet the sky scene
     * indexes: phase {@code i} sits in column {@code i % 4}, row {@code i / 4}.
     */
    @Override
    public Image loadMoonTexture() throws IOException {
        MoonPhase[] phases = MoonPhase.values();
        if (phases.length != MOON_SHEET_COLUMNS * MOON_SHEET_ROWS) {
            throw new IOException("Expected " + MOON_SHEET_COLUMNS * MOON_SHEET_ROWS
                    + " moon phases, found " + phases.length);
        }
        byte[] sheet = null;
        int cellWidth = 0;
        int cellHeight = 0;
        int sheetWidth = 0;
        for (MoonPhase phase : phases) {
            Identifier id = Identifier.withDefaultNamespace(
                    MOON_PHASE_DIRECTORY + phase.getSerializedName() + ".png");
            Image cell = load(id);
            if (sheet == null) {
                cellWidth = cell.width;
                cellHeight = cell.height;
                sheetWidth = cellWidth * MOON_SHEET_COLUMNS;
                sheet = new byte[sheetWidth * cellHeight * MOON_SHEET_ROWS * 4];
            } else if (cell.width != cellWidth || cell.height != cellHeight) {
                throw new IOException("Moon phase texture " + id + " is "
                        + cell.width + "x" + cell.height + ", expected "
                        + cellWidth + "x" + cellHeight);
            }
            int originX = (phase.index() % MOON_SHEET_COLUMNS) * cellWidth;
            int originY = (phase.index() / MOON_SHEET_COLUMNS) * cellHeight;
            for (int y = 0; y < cellHeight; y++) {
                System.arraycopy(
                        cell.rgba,
                        y * cellWidth * 4,
                        sheet,
                        ((originY + y) * sheetWidth + originX) * 4,
                        cellWidth * 4);
            }
        }
        return new Image(sheet, sheetWidth, cellHeight * MOON_SHEET_ROWS);
    }

    /**
     * Returns the star field vanilla's sky renderer builds. The sky renderer is
     * created lazily by the first sky pass, so when none has been built yet one
     * is constructed and closed here, which runs the same builder.
     */
    @Override
    public float[] copyStarVertices() {
        float[] stars = MinecraftStarField.copy();
        if (stars != null) {
            return stars;
        }
        Minecraft client = Minecraft.getInstance();
        try (SkyRenderer ignored = new SkyRenderer(
                client.getTextureManager(),
                client.getAtlasManager(),
                client.gameRenderer.mainRenderTarget())) {
            stars = MinecraftStarField.copy();
        }
        if (stars == null) {
            throw new IllegalStateException("Minecraft star field capture is unavailable");
        }
        return stars;
    }

    private static Image load(Identifier id) throws IOException {
        Minecraft client = Minecraft.getInstance();
        net.minecraft.server.packs.resources.Resource resource =
                client.getResourceManager().getResource(id)
                        .orElseThrow(() -> new IOException("Missing texture " + id));
        try (NativeImage image = NativeImage.read(resource.open())) {
            int width = image.getWidth();
            int height = image.getHeight();
            byte[] rgba = new byte[width * height * 4];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = image.getPixel(x, y);
                    int index = (y * width + x) * 4;
                    rgba[index] = (byte) ((argb >>> 16) & 0xFF);
                    rgba[index + 1] = (byte) ((argb >>> 8) & 0xFF);
                    rgba[index + 2] = (byte) (argb & 0xFF);
                    rgba[index + 3] = (byte) ((argb >>> 24) & 0xFF);
                }
            }
            return new Image(rgba, width, height);
        }
    }
}
