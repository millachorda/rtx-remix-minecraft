/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import java.io.IOException;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The texture detail setting, and how much of it fits in video memory.
 *
 * <p>Textures that no resource pack gives sidecars get a finer albedo, a normal map, and roughness made from their
 * own pixels by {@link DetailSynthesizer}. {@code -Drtxremix.textureDetail=false} turns all of it off.
 */
public final class TextureDetail {
    private static final Logger LOGGER = LoggerFactory.getLogger(TextureDetail.class);

    public static final String SETTING_ID = "materials.textureDetail";
    public static final int OFF = 0;
    public static final int NORMAL = 1;
    public static final int HIGH = 2;
    public static final int DEFAULT = NORMAL;

    private static final boolean ENABLED =
            !"false".equalsIgnoreCase(System.getProperty("rtxremix.textureDetail"));
    private static final int MAX_SIZE = 512;
    private static final long MB = 1024L * 1024L;
    /** Most video memory the block atlas may gain. */
    static final long BLOCK_BUDGET = 125 * MB;
    /** Most video memory all generated entity textures may take. */
    public static final long ENTITY_BUDGET = 110 * MB;

    private static volatile int level = DEFAULT;
    private static volatile Path cacheFolder;
    private static DetailTable table;
    private static boolean tableFailed;

    private TextureDetail() {}

    public static int level() {
        return level;
    }

    /** @return whether the level changed, so textures need a reload */
    public static boolean setLevel(int value) {
        int next = Math.max(OFF, Math.min(HIGH, value));
        boolean changed = next != level;
        level = next;
        return changed && ENABLED;
    }

    /** Names the game folder, under which generated textures are kept between launches. */
    public static void useGameFolder(Path game) {
        cacheFolder = game.resolve("rtx-remix-cache").resolve("texture-detail");
    }

    static Path cacheFolder() {
        return cacheFolder;
    }

    /**
     * The rule for a texture path such as {@code entity/cow/cow}, or null when detail is off or the texture must
     * stay as it is.
     */
    public static DetailTable.Rule rule(String path) {
        if (!ENABLED || level == OFF) {
            return null;
        }
        DetailTable loaded = table();
        DetailTable.Rule rule = loaded == null ? null : loaded.rule(path);
        return rule == null || rule.isNone() ? null : rule;
    }

    private static synchronized DetailTable table() {
        if (table == null && !tableFailed) {
            try {
                table = DetailTable.load();
            } catch (IOException | RuntimeException e) {
                tableFailed = true;
                LOGGER.error("Texture detail is off: its table could not be read", e);
            }
        }
        return table;
    }

    static int tableFingerprint() {
        DetailTable loaded = table();
        return loaded == null ? 0 : loaded.fingerprint;
    }

    /** The upscale factor an entity texture of this size asks for. */
    public static int entityScale(int width, int height) {
        int scale = level == HIGH ? 8 : 4;
        while (scale > 1 && Math.max(width, height) * scale > MAX_SIZE) {
            scale /= 2;
        }
        return scale;
    }

    /** Source texels to one texel of the usual 64-texel entity layout. */
    public static int entityDensity(int width, int height) {
        return Math.max(1, Math.min(width, height) / 64);
    }

    /** Video memory of one generated set with its mip chain; the runtime keeps a normal map as two channels. */
    public static long videoBytes(int width, int height, boolean metallic) {
        return (long) width * height * (metallic ? 8 : 7) * 4 / 3;
    }

    /** How much larger the block atlas's textures are made. */
    public static final class BlockScale {
        public final int albedo;
        /** Of the normal map and the roughness. */
        public final int relief;

        BlockScale(int albedo, int relief) {
            this.albedo = albedo;
            this.relief = relief;
        }

        /** Video memory gained over an atlas of this size left as it is. */
        public long addedBytes(int width, int height) {
            return (long) width * height * ((albedo * albedo - 1) * 4L + (relief * relief - 1) * 3L) * 4 / 3;
        }
    }

    /**
     * The finest scales a block atlas of this size can take within the budget. Relief goes before colour: light
     * shows it, and the source already has the colour.
     */
    public static BlockScale blockScale(int width, int height) {
        for (int[] scales : new int[][] {{4, 4}, {2, 4}, {2, 2}, {1, 2}}) {
            BlockScale scale = new BlockScale(scales[0], scales[1]);
            if (scale.addedBytes(width, height) <= BLOCK_BUDGET) {
                return scale;
            }
        }
        return new BlockScale(1, 1);
    }
}
