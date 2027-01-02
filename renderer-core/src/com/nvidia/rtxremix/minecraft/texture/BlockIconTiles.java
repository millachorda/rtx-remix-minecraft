/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager.SpriteEntry;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The block atlas's finished materials, reduced to one small tile for each sprite, so that block icons in Minecraft's
 * GUI can show the same colour, relief, roughness, metal, and glow as the blocks in the world.
 *
 * <p>An icon shows a block face about 42 pixels wide at GUI scale 6, so 32 to 64 texels are all it
 * can show, while the atlas itself may be 8192 texels wide. Built on the render thread while {@link BlockAtlasTextures} uploads
 * the atlas; the Minecraft layer copies {@link #colour} and {@link #surface} to the GPU and calls {@link #release}.
 */
public final class BlockIconTiles {
    public static final String SETTING_ID = "materials.blockIcons";
    public static final boolean DEFAULT_ENABLED = true;
    /** Texels each way of the tile of a sprite finer than 32 texels, and of the cells the textures are made of. */
    static final int CELL = 32;
    /** Most video memory the tiles may take; above it every tile is one cell. */
    private static final long BUDGET = 48L << 20;
    /** Sprites to a row of the table. */
    private static final int TABLE_COLUMNS = 64;

    private static volatile boolean enabled = DEFAULT_ENABLED;
    private static volatile BlockIconTiles latest;

    /** Size of both textures in cells. */
    private final int columns;
    private final int rows;
    /** Each tile's left and top cell and its size in cells. */
    private final int[] place;
    /** Albedo in RGB and glow in A, {@link #width()} by {@link #height()} texels. */
    private byte[] colour;
    /** Normal X and Y, roughness, and metallic. */
    private byte[] surface;
    private final List<SpriteEntry> sprites;
    private final Map<Object, Integer> tileBySprite = new HashMap<>();

    BlockIconTiles(List<SpriteEntry> atlasSprites) {
        // Some versions keep flat item sprites in the block atlas too; no 3D block icon uses them.
        sprites = atlasSprites.stream()
                .filter(sprite -> !sprite.name.startsWith("item/", sprite.name.indexOf(':') + 1))
                .collect(Collectors.toList());
        place = new int[sprites.size() * 3];
        int fine = (int) sprites.stream().filter(BlockIconTiles::isFine).count();
        // Fine sprites first and two cells wide, so the small ones fill what is left without a gap.
        boolean large = (fine * 4L + sprites.size() - fine) * CELL * CELL * 8 <= BUDGET;
        int cells = large ? fine * 4 + sprites.size() - fine : sprites.size();
        columns = Math.max(2, ((int) Math.ceil(Math.sqrt(cells)) + 1) / 2 * 2);
        int next = 0;
        if (large) {
            for (int i = 0; i < sprites.size(); i++) {
                if (isFine(sprites.get(i))) {
                    put(i, next % (columns / 2) * 2, next / (columns / 2) * 2, 2);
                    next++;
                }
            }
        }
        int firstRow = (next + columns / 2 - 1) / (columns / 2) * 2;
        next = 0;
        for (int i = 0; i < sprites.size(); i++) {
            if (!large || !isFine(sprites.get(i))) {
                put(i, next % columns, firstRow + next / columns, 1);
                next++;
            }
        }
        rows = Math.max(1, firstRow + (next + columns - 1) / columns);
        colour = new byte[width() * height() * 4];
        surface = new byte[colour.length];
        for (int i = 0; i < surface.length; i += 4) {
            surface[i] = (byte) 128;
            surface[i + 1] = (byte) 128;
            surface[i + 2] = (byte) 180;
        }
        for (int i = 0; i < sprites.size(); i++) {
            tileBySprite.put(sprites.get(i).id, i);
        }
    }

    private static boolean isFine(SpriteEntry sprite) {
        return sprite.pixW >= 2 * CELL;
    }

    private void put(int tile, int column, int row, int size) {
        place[tile * 3] = column;
        place[tile * 3 + 1] = row;
        place[tile * 3 + 2] = size;
    }

    /** Width of both textures. */
    public int width() {
        return columns * CELL;
    }

    /** Height of both textures. */
    public int height() {
        return rows * CELL;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** @return whether the tiles are wanted now and were not built, so materials need a reload */
    public static boolean setEnabled(boolean value) {
        enabled = value;
        return value && latest == null;
    }

    /** The tiles of the current block atlas, or null when there are none. */
    public static BlockIconTiles latest() {
        return latest;
    }

    static void publish(BlockIconTiles tiles) {
        latest = tiles;
    }

    /** The tile of a sprite by its {@link BlockTextureManager.SpriteData#id}, or -1. */
    public int tile(Object spriteId) {
        return tileBySprite.getOrDefault(spriteId, -1);
    }

    /** Whether the sprite's colour changes by the tick, so that it must come from Minecraft's own atlas. */
    public boolean isAnimated(int tile) {
        return sprites.get(tile).animated;
    }

    /** Width of {@link #table} in texels: three to a sprite. */
    public int tableWidth() {
        return TABLE_COLUMNS * 3;
    }

    public int tableHeight() {
        return Math.max(1, (sprites.size() + TABLE_COLUMNS - 1) / TABLE_COLUMNS);
    }

    /**
     * An RGBA texture that tells the shader where every sprite is, in tile order. Its first texel holds the sprite's x
     * and y in the atlas and the second its width and height, each as a low and a high byte; older versions have no
     * texture format that holds the numbers themselves. The third holds the tile's column, row, and size in cells.
     */
    public byte[] table() {
        byte[] table = new byte[tableWidth() * tableHeight() * 4];
        for (int i = 0; i < sprites.size(); i++) {
            SpriteEntry sprite = sprites.get(i);
            int[] values = {sprite.pixX, sprite.pixY, sprite.pixW, sprite.pixH};
            for (int v = 0; v < values.length; v++) {
                table[i * 12 + v * 2] = (byte) values[v];
                table[i * 12 + v * 2 + 1] = (byte) (values[v] >> 8);
            }
            for (int v = 0; v < 3; v++) {
                table[i * 12 + 8 + v] = (byte) place[i * 3 + v];
            }
        }
        return table;
    }

    /** Null after {@link #release}. */
    public byte[] colour() {
        return colour;
    }

    /** Null after {@link #release}. */
    public byte[] surface() {
        return surface;
    }

    /** Drops the texels once they are on the GPU. */
    public void release() {
        colour = null;
        surface = null;
    }

    /**
     * Takes what an icon needs from one finished atlas texture; other names are ignored.
     *
     * @param scale how many times larger than the sprites' own texels the texture is
     */
    void read(String name, byte[] atlas, int width, int scale) {
        switch (name) {
            case "atlas_albedo":
                forEachTexel(width, scale, 4, (from, count, to) -> {
                    int r = 0, g = 0, b = 0, weight = 0;
                    for (int i = 0; i < count; i++) {
                        int a = atlas[from[i] + 3] & 0xFF;
                        r += (atlas[from[i]] & 0xFF) * a;
                        g += (atlas[from[i] + 1] & 0xFF) * a;
                        b += (atlas[from[i] + 2] & 0xFF) * a;
                        weight += a;
                    }
                    if (weight > 0) {
                        colour[to] = (byte) (r / weight);
                        colour[to + 1] = (byte) (g / weight);
                        colour[to + 2] = (byte) (b / weight);
                    }
                });
                break;
            case "atlas_normal":
                forEachTexel(width, scale, 4, (from, count, to) -> {
                    surface[to] = average(atlas, from, count, 0);
                    surface[to + 1] = average(atlas, from, count, 1);
                });
                break;
            case "atlas_roughness":
                forEachTexel(width, scale, 1, (from, count, to) ->
                        surface[to + 2] = average(atlas, from, count, 0));
                break;
            case "atlas_metallic":
                forEachTexel(width, scale, 1, (from, count, to) ->
                        surface[to + 3] = average(atlas, from, count, 0));
                break;
            case "atlas_emissive":
                // The emissive texture is the albedo times the glow, and the albedo is already here.
                forEachTexel(width, scale, 4, (from, count, to) -> {
                    int glow = 0;
                    int full = 0;
                    for (int c = 0; c < 3; c++) {
                        glow += average(atlas, from, count, c) & 0xFF;
                        full += colour[to + c] & 0xFF;
                    }
                    colour[to + 3] = (byte) (full == 0 ? 0 : Math.min(255, glow * 255 / full));
                });
                break;
            default:
                break;
        }
    }

    private static byte average(byte[] atlas, int[] from, int count, int channel) {
        int sum = count / 2;
        for (int i = 0; i < count; i++) {
            sum += atlas[from[i] + channel] & 0xFF;
        }
        return (byte) (sum / count);
    }

    private interface Texel {
        /** @param from the first {@code count} entries are the byte offsets to average */
        void write(int[] from, int count, int to);
    }

    /** At most this many samples each way; a texture finer than that is averaged over an even grid. */
    private static final int SAMPLES = 4;

    private void forEachTexel(int width, int scale, int channels, Texel texel) {
        IntStream.range(0, sprites.size()).parallel().forEach(tile -> {
            SpriteEntry sprite = sprites.get(tile);
            int w = sprite.pixW * scale;
            int h = sprite.pixH * scale;
            int tileSize = place[tile * 3 + 2] * CELL;
            int stepsX = Math.max(1, Math.min(SAMPLES, w / tileSize));
            int stepsY = Math.max(1, Math.min(SAMPLES, h / tileSize));
            int[] from = new int[stepsX * stepsY];
            for (int y = 0; y < tileSize; y++) {
                for (int x = 0; x < tileSize; x++) {
                    int count = 0;
                    for (int sy = 0; sy < stepsY; sy++) {
                        int py = sprite.pixY * scale + (y * stepsY + sy) * h / (tileSize * stepsY);
                        for (int sx = 0; sx < stepsX; sx++) {
                            int px = sprite.pixX * scale + (x * stepsX + sx) * w / (tileSize * stepsX);
                            from[count++] = (py * width + px) * channels;
                        }
                    }
                    int to = ((place[tile * 3 + 1] * CELL + y) * width() + place[tile * 3] * CELL + x) * 4;
                    texel.write(from, count, to);
                }
            }
        });
    }
}
