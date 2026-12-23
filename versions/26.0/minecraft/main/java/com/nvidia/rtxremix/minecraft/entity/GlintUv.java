/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

/**
 * Vanilla's enchantment-glint texturing, split into the part that is fixed per vertex
 * and the part that moves with time.
 *
 * <p>Vanilla samples the glint texture at {@code T(t) * Rz(10 deg) * S(scale) * uv}
 * ({@code TextureTransform.setupGlintTexturing}): the layer's UV, scaled, turned ten
 * degrees, then translated by an offset that scrolls with wall time. The rotation and
 * scale are the same every frame, so the capture bakes them into the overlay mesh's
 * texture coordinates ({@link #u}, {@link #v}) and the mesh stays a rigid, pooled one.
 * The translation is a pure scroll of a texture that tiles, so it is applied to the
 * texture instead: each frame the glint texture is resampled shifted by the offset
 * ({@link #scrollGlint}) and uploaded over the overlay material's texture.
 *
 * <p>Pure arithmetic: no Minecraft state, no allocation.
 */
public final class GlintUv {

    /** The ten-degree turn vanilla gives every glint layer. */
    private static final double ROTATION = Math.PI / 18.0;
    static final float COS = (float) Math.cos(ROTATION);
    static final float SIN = (float) Math.sin(ROTATION);

    /** {@code GLINT_TEXTURING}: items, over their atlas coordinates. */
    public static final float ITEM_SCALE = 8.0F;
    /** {@code ENTITY_GLINT_TEXTURING}: tridents, shields. */
    public static final float ENTITY_SCALE = 0.5F;
    /** {@code ARMOR_ENTITY_GLINT_TEXTURING}: worn armor. */
    public static final float ARMOR_SCALE = 0.16F;

    /** The scale vanilla's sheeted decal projection gives the special-foil coordinates. */
    public static final float DECAL_TEXTURE_SCALE = 0.0078125F;

    private GlintUv() {}

    /** The glint U of a vertex with layer coordinates ({@code u}, {@code v}), before scrolling. */
    public static float u(float scale, float u, float v) {
        return COS * scale * u - SIN * scale * v;
    }

    /** The glint V of a vertex with layer coordinates ({@code u}, {@code v}), before scrolling. */
    public static float v(float scale, float u, float v) {
        return SIN * scale * u + COS * scale * v;
    }

    /**
     * Vanilla's glint clock, {@code Util.getMillis() * glintSpeed * 8}, in the units the
     * offsets below take.
     */
    public static long glintMillis(long wallMillis, double glintSpeed) {
        return (long) (wallMillis * glintSpeed * 8.0);
    }

    /** The U translation vanilla applies after rotation and scale. */
    public static float scrollU(long glintMillis) {
        return -(float) Math.floorMod(glintMillis, 110000L) / 110000.0F;
    }

    /** The V translation vanilla applies after rotation and scale. */
    public static float scrollV(long glintMillis) {
        return (float) Math.floorMod(glintMillis, 30000L) / 30000.0F;
    }

    /**
     * Writes the glint texture as the overlay draws it this frame: {@code src}, an RGBA
     * texture that tiles, sampled bilinearly at {@code (x + offsetU, y + offsetV)} with
     * offsets in texture units, so an overlay coordinate {@code x} reads what vanilla
     * reads at {@code x + offset}. Colour becomes what vanilla's glint adds over the
     * surface, {@code glint.rgb * glint.rgb * strength}; alpha is opaque, so an additive
     * emissive material adds exactly that.
     *
     * @param strength the glint strength option, vanilla's {@code GlintAlpha}
     */
    public static void scrollGlint(byte[] src, int width, int height,
                                   float offsetU, float offsetV, float strength, byte[] dst) {
        float shiftX = offsetU * width;
        float shiftY = offsetV * height;
        float baseX = (float) Math.floor(shiftX);
        float baseY = (float) Math.floor(shiftY);
        float fx = shiftX - baseX;
        float fy = shiftY - baseY;
        int ox = Math.floorMod((int) baseX, width);
        int oy = Math.floorMod((int) baseY, height);
        float w00 = (1.0F - fx) * (1.0F - fy);
        float w10 = fx * (1.0F - fy);
        float w01 = (1.0F - fx) * fy;
        float w11 = fx * fy;
        float gain = Math.max(0.0F, strength) / 255.0F;
        for (int y = 0; y < height; y++) {
            int y0 = (y + oy) % height;
            int y1 = (y0 + 1) % height;
            int row0 = y0 * width;
            int row1 = y1 * width;
            int out = y * width * 4;
            for (int x = 0; x < width; x++) {
                int x0 = (x + ox) % width;
                int x1 = (x0 + 1) % width;
                int i00 = (row0 + x0) * 4;
                int i10 = (row0 + x1) * 4;
                int i01 = (row1 + x0) * 4;
                int i11 = (row1 + x1) * 4;
                for (int c = 0; c < 3; c++) {
                    float sample = w00 * (src[i00 + c] & 0xFF) + w10 * (src[i10 + c] & 0xFF)
                            + w01 * (src[i01 + c] & 0xFF) + w11 * (src[i11 + c] & 0xFF);
                    // (sample / 255)^2 * strength, back in 8-bit units.
                    int value = (int) (sample * sample * gain + 0.5F);
                    dst[out + c] = (byte) Math.min(255, value);
                }
                dst[out + 3] = (byte) 0xFF;
                out += 4;
            }
        }
    }

    /**
     * Writes the glint as it falls on a surface texture this frame, in the surface's own
     * coordinates: texel ({@code x}, {@code y}) of a {@code width} x {@code height}
     * texture holds the glint vanilla adds at surface UV ((x + 0.5) / width,
     * (y + 0.5) / height), that is the glint texture sampled bilinearly at
     * {@code (u, v)} of that UV plus the scroll offset, coloured as {@link #scrollGlint}
     * colours it. Where {@code covered} is false the surface fragment is discarded in
     * vanilla and the texel is transparent black, so an alpha-weighted emissive material
     * adds nothing there.
     */
    public static void maskedGlint(byte[] glint, int glintWidth, int glintHeight,
                                   boolean[] covered, int width, int height, float scale,
                                   float offsetU, float offsetV, float strength, byte[] dst) {
        float gain = Math.max(0.0F, strength) / 255.0F;
        for (int y = 0; y < height; y++) {
            float sv = (y + 0.5F) / height;
            for (int x = 0; x < width; x++) {
                int out = (y * width + x) * 4;
                if (!covered[y * width + x]) {
                    dst[out] = 0;
                    dst[out + 1] = 0;
                    dst[out + 2] = 0;
                    dst[out + 3] = 0;
                    continue;
                }
                float su = (x + 0.5F) / width;
                // Glint texel coordinates, texel centres at whole numbers.
                float gx = (u(scale, su, sv) + offsetU) * glintWidth - 0.5F;
                float gy = (v(scale, su, sv) + offsetV) * glintHeight - 0.5F;
                float bx = (float) Math.floor(gx);
                float by = (float) Math.floor(gy);
                float fx = gx - bx;
                float fy = gy - by;
                int x0 = Math.floorMod((int) bx, glintWidth);
                int y0 = Math.floorMod((int) by, glintHeight);
                int x1 = (x0 + 1) % glintWidth;
                int y1 = (y0 + 1) % glintHeight;
                int i00 = (y0 * glintWidth + x0) * 4;
                int i10 = (y0 * glintWidth + x1) * 4;
                int i01 = (y1 * glintWidth + x0) * 4;
                int i11 = (y1 * glintWidth + x1) * 4;
                float w00 = (1.0F - fx) * (1.0F - fy);
                float w10 = fx * (1.0F - fy);
                float w01 = (1.0F - fx) * fy;
                float w11 = fx * fy;
                for (int c = 0; c < 3; c++) {
                    float sample = w00 * (glint[i00 + c] & 0xFF) + w10 * (glint[i10 + c] & 0xFF)
                            + w01 * (glint[i01 + c] & 0xFF) + w11 * (glint[i11 + c] & 0xFF);
                    dst[out + c] = (byte) Math.min(255, (int) (sample * sample * gain + 0.5F));
                }
                dst[out + 3] = (byte) 0xFF;
            }
        }
    }
}
