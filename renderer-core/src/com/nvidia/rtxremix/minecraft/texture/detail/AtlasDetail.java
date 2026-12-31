/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import java.util.Arrays;
import java.util.List;

/** Runs {@link DetailSynthesizer} over the sprites of a stitched atlas. */
public final class AtlasDetail {
    /** One sprite to refine; texels outside every region keep the source's colour and a flat normal. */
    public static final class Region {
        final String path;
        final int x;
        final int y;
        final int width;
        final int height;
        final int density;
        final DetailTable.Rule rule;

        public Region(String path, int x, int y, int width, int height, int density, DetailTable.Rule rule) {
            this.path = path;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.density = density;
            this.rule = rule;
        }
    }

    private AtlasDetail() {}

    /** Refines {@code regions} on the shared worker pool; {@code rgba} is only read. */
    public static DetailSynthesizer.Result synthesize(
            byte[] rgba, int width, int height, int scale, List<Region> regions) {
        int w = width * scale;
        int h = height * scale;
        byte[] albedo = enlarge(rgba, width, height, 4, scale);
        byte[] normal = new byte[albedo.length];
        for (int i = 0; i < normal.length; i += 4) {
            normal[i] = (byte) 128;
            normal[i + 1] = (byte) 128;
            normal[i + 2] = (byte) 255;
            normal[i + 3] = (byte) 255;
        }
        byte[] roughness = new byte[w * h];
        Arrays.fill(roughness, (byte) 180);
        byte[] metallic = new byte[w * h];
        // Sprites do not overlap, so the workers write to separate texels.
        regions.parallelStream().forEach(region -> {
            byte[] source = new byte[region.width * region.height * 4];
            for (int y = 0; y < region.height; y++) {
                System.arraycopy(rgba, ((region.y + y) * width + region.x) * 4,
                        source, y * region.width * 4, region.width * 4);
            }
            DetailSynthesizer.Result made = DetailSynthesizer.synthesize(
                    source, region.width, region.height, scale, region.density, region.rule, region.path.hashCode());
            for (int y = 0; y < made.height; y++) {
                int from = y * made.width;
                int to = (region.y * scale + y) * w + region.x * scale;
                System.arraycopy(made.albedo, from * 4, albedo, to * 4, made.width * 4);
                System.arraycopy(made.normal, from * 4, normal, to * 4, made.width * 4);
                System.arraycopy(made.roughness, from, roughness, to, made.width);
                if (made.metallic != null) {
                    System.arraycopy(made.metallic, from, metallic, to, made.width);
                }
            }
        });
        return new DetailSynthesizer.Result(w, h, albedo, normal, roughness, metallic);
    }

    /** Averages every {@code factor} by {@code factor} texels of an RGBA image into one. */
    public static byte[] shrink(byte[] rgba, int width, int height, int factor) {
        if (factor == 1) {
            return rgba;
        }
        int w = width / factor;
        int h = height / factor;
        byte[] out = new byte[w * h * 4];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                for (int c = 0; c < 4; c++) {
                    int sum = factor * factor / 2;
                    for (int dy = 0; dy < factor; dy++) {
                        for (int dx = 0; dx < factor; dx++) {
                            sum += rgba[((y * factor + dy) * width + x * factor + dx) * 4 + c] & 0xFF;
                        }
                    }
                    out[(y * w + x) * 4 + c] = (byte) (sum / (factor * factor));
                }
            }
        }
        return out;
    }

    /** Repeats every texel {@code scale} times each way. */
    public static byte[] enlarge(byte[] pixels, int width, int height, int channels, int scale) {
        if (scale == 1) {
            return pixels.clone();
        }
        int row = width * scale * channels;
        byte[] out = new byte[row * height * scale];
        for (int y = 0; y < height; y++) {
            int start = y * scale * row;
            for (int x = 0; x < width; x++) {
                for (int s = 0; s < scale; s++) {
                    System.arraycopy(pixels, (y * width + x) * channels,
                            out, start + (x * scale + s) * channels, channels);
                }
            }
            for (int s = 1; s < scale; s++) {
                System.arraycopy(out, start, out, start + s * row, row);
            }
        }
        return out;
    }
}
