/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds a finer albedo, normal map, and roughness from the pixels of a texture that has no sidecars.
 *
 * <p>The result depends only on the arguments, so a reload produces the same bytes and the runtime keeps its
 * converted normal map. Every pattern repeats over the texture, so a tiling block stays seamless.
 */
public final class DetailSynthesizer {
    /** Raise when the output for the same input changes, to drop cached results. */
    static final int VERSION = 1;

    private static final float MAX_SLOPE = 1.3f;
    /** Largest colour distance, 0 to 255 a channel, that still blends between source texels. */
    private static final float BLEND_DISTANCE = 42f;

    /** Colour distance, summed over the channels, above which an edge keeps close to where the source draws it. */
    private static final int SHARP_CONTRAST = 170;

    /** How far a channel's mean may drift; near-white textures need it to keep any shading. */
    private static final double MEAN_TOLERANCE = 0.018;

    /** One generated texture set; the normal map is RGBA in the DirectX convention, as LabPBR's is. */
    public static final class Result {
        public final int width;
        public final int height;
        public final byte[] albedo;
        public final byte[] normal;
        public final byte[] roughness;
        /** Null when no texel is metal. */
        public final byte[] metallic;

        Result(int width, int height, byte[] albedo, byte[] normal, byte[] roughness, byte[] metallic) {
            this.width = width;
            this.height = height;
            this.albedo = albedo;
            this.normal = normal;
            this.roughness = roughness;
            this.metallic = metallic;
        }
    }

    /** The layers of one class over the whole output, before classes are combined. */
    private static final class Field {
        final float[] height;
        /** Source position the colour of each output texel comes from, and how much lighter or darker it gets. */
        final float[] colorX;
        final float[] colorY;
        final float[] shade;

        Field(int pixels) {
            height = new float[pixels];
            colorX = new float[pixels];
            colorY = new float[pixels];
            shade = new float[pixels];
        }
    }

    private final byte[] source;
    private final int sourceW;
    private final int sourceH;
    private final int scale;
    private final int width;
    private final int height;
    /** Source texels to a texel of a 16-texel block; above 1 for a high-resolution pack. */
    private final float density;
    private final int seed;
    private final DetailTable.Rule rule;
    /** Texels whose colour must not wander, or null. */
    private boolean[] marks;

    private DetailSynthesizer(byte[] rgba, int w, int h, int scale, int density, DetailTable.Rule rule, int seed) {
        this.source = rgba;
        this.sourceW = w;
        this.sourceH = h;
        this.scale = scale;
        this.width = w * scale;
        this.height = h * scale;
        this.density = density;
        this.rule = rule;
        this.seed = seed;
    }

    /**
     * @param rgba    source pixels, not modified
     * @param scale   whole upscale factor
     * @param density source texels to one texel of a 16-texel block
     */
    public static Result synthesize(
            byte[] rgba, int w, int h, int scale, int density, DetailTable.Rule rule, int seed) {
        return new DetailSynthesizer(rgba, w, h, scale, Math.max(1, density), rule, seed).run();
    }

    private Result run() {
        DetailMaterial[] classes = classify();
        Map<DetailMaterial, Field> fields = new LinkedHashMap<>();
        for (DetailMaterial material : classes) {
            if (material != null && !fields.containsKey(material)) {
                fields.put(material, buildField(material));
            }
        }

        int pixels = width * height;
        float[] heights = new float[pixels];
        byte[] albedo = new byte[pixels * 4];
        byte[] roughness = new byte[pixels];
        byte[] metallic = null;
        float[] rgb = new float[3];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                int texel = (y / scale) * sourceW + x / scale;
                DetailMaterial material = classes[texel];
                albedo[i * 4 + 3] = source[texel * 4 + 3];
                if (material == null) {
                    System.arraycopy(source, texel * 4, albedo, i * 4, 3);
                    roughness[i] = (byte) 180;
                    continue;
                }
                Field field = fields.get(material);
                float bump = field.height[i];
                sampleColor(classes, material, texel, x, y, field.colorX[i], field.colorY[i], rgb);
                float gain = 1f + field.shade[i];
                for (int c = 0; c < 3; c++) {
                    albedo[i * 4 + c] = (byte) toByte(rgb[c] * gain);
                }
                heights[i] = bump * amplitude(material)
                        + material.relief * (rgb[0] * 0.30f + rgb[1] * 0.59f + rgb[2] * 0.11f) / 255f;
                float rough = material.roughness - material.roughnessSpread * clamp(bump, -1f, 1f);
                if (material.gemGloss > 0f) {
                    float high = Math.max(rgb[0], Math.max(rgb[1], rgb[2]));
                    float low = Math.min(rgb[0], Math.min(rgb[1], rgb[2]));
                    rough -= material.gemGloss * (high - low) / Math.max(1f, high);
                }
                roughness[i] = (byte) toByte(clamp(rough, 0.04f, 1f) * 255f);
                if (material.metal) {
                    if (metallic == null) {
                        metallic = new byte[pixels];
                    }
                    metallic[i] = (byte) 255;
                }
            }
        }
        matchMeanColor(albedo);
        return new Result(width, height, albedo, buildNormals(classes, heights), roughness, metallic);
    }

    // ---- classes ----

    private DetailMaterial[] classify() {
        DetailMaterial[] classes = new DetailMaterial[sourceW * sourceH];
        Arrays.fill(classes, rule.material);
        if (rule.colors.length > 0) {
            for (int i = 0; i < classes.length; i++) {
                int nearest = 0;
                float best = Float.MAX_VALUE;
                for (int c = 0; c < rule.colors.length; c++) {
                    float d = distance(i, rule.colors[c]);
                    if (d < best) {
                        best = d;
                        nearest = c;
                    }
                }
                classes[i] = rule.colorMaterials[nearest];
            }
        }
        // Parts are written for the vanilla layout; a pack may scale it but not reshape it.
        if (rule.parts.length > 0 && rule.size != null && sourceW % rule.size[0] == 0
                && sourceH * rule.size[0] == sourceW * rule.size[1]) {
            int f = sourceW / rule.size[0];
            for (int p = 0; p < rule.parts.length; p++) {
                int[] part = rule.parts[p];
                for (int y = part[1] * f; y < Math.min(sourceH, (part[1] + part[3]) * f); y++) {
                    for (int x = part[0] * f; x < Math.min(sourceW, (part[0] + part[2]) * f); x++) {
                        classes[y * sourceW + x] = rule.partMaterials[p];
                    }
                }
            }
        }
        // A pack above 256 texels draws an eye with more texels than the finder looks for.
        if (rule.material != null && rule.material.eyes && sourceW <= 256) {
            boolean[] found = EyeFinder.marks(source, sourceW, sourceH);
            for (int texel : EyeFinder.find(source, found, sourceW, sourceH)) {
                classes[texel] = rule.eye;
            }
            marks = rule.material.keepMarks ? found : null;
        }
        return classes;
    }

    private float distance(int texel, int rgb) {
        float r = (source[texel * 4] & 0xFF) - ((rgb >> 16) & 0xFF);
        float g = (source[texel * 4 + 1] & 0xFF) - ((rgb >> 8) & 0xFF);
        float b = (source[texel * 4 + 2] & 0xFF) - (rgb & 0xFF);
        return r * r + g * g + b * b;
    }

    // ---- layers ----

    /** Every layer's height, normalised so {@link #amplitude} times it is the height in texels. */
    private Field buildField(DetailMaterial m) {
        Field field = new Field(width * height);
        float amplitude = amplitude(m);
        // Coordinates in texels of a 16-texel block.
        float unit = 1f / (scale * density);
        float w = width * unit;
        float h = height * unit;
        float[] fibres = m.fibre > 0f ? buildFibres(m, unit) : null;
        float[] tuft = new float[4];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                float u = (x + 0.5f) * unit;
                float v = (y + 0.5f) * unit;
                float bump = 0f;
                float colorX = u;
                float colorY = v;
                if (m.tuft > 0f) {
                    float bend = m.swirl * noise(u, v, w, h, 6f, 11);
                    if (m.across) {
                        tuft(m, v + bend, u, h, w, tuft);
                        float center = tuft[2] - bend;
                        tuft[2] = tuft[3];
                        tuft[3] = center;
                    } else {
                        tuft(m, u + bend, v, w, h, tuft);
                        tuft[2] -= bend;
                    }
                    bump += m.tuft * tuft[0];
                    field.shade[i] = tuft[1];
                    colorX = u + clamp((tuft[2] - u) * m.warp, -0.8f, 0.8f);
                    colorY = v + clamp((tuft[3] - v) * m.warp, -0.8f, 0.8f);
                }
                if (fibres != null) {
                    bump += m.fibre * fibres[i];
                }
                if (m.cell > 0f) {
                    bump += m.cell * cells(u, v, w, h, m.cellSize);
                }
                if (m.curl > 0f) {
                    bump += m.curl * curls(u, v, w, h, m.curlSize);
                }
                if (m.weave > 0f) {
                    bump += m.weave * weave(u, v, w, h, m.weaveSize);
                }
                if (m.lump > 0f) {
                    bump += m.lump * (noise(u, v, w, h, m.lumpSize, 21)
                            + 0.5f * noise(u, v, w, h, m.lumpSize * 0.5f, 22));
                }
                if (m.grain > 0f) {
                    bump += m.grain * (hash(x, y, seed + 31) * 2f - 1f);
                }
                float level = amplitude > 0f ? bump / amplitude : 0f;
                field.height[i] = level;
                field.colorX[i] = colorX * density;
                field.colorY[i] = colorY * density;
                float patch = m.tuft > 0f ? field.shade[i] : noise(u, v, w, h, 3f, 23);
                // Gaps lose more light than tops gain: little sky reaches them.
                field.shade[i] = m.mottle * patch
                        + m.tint * clamp(level < 0f ? 1.5f * level : 0.6f * level, -1.5f, 1f)
                        + (fibres == null ? 0f : m.fibreTint * fibres[i]);
            }
        }
        return field;
    }

    private static float amplitude(DetailMaterial m) {
        return m.tuft + m.fibre + m.cell + m.curl + m.weave + m.lump + m.grain;
    }

    /**
     * One layer of overlapping shapes. An upper row lies on the row below it, as fur, feathers, and scales do.
     *
     * @param out height from -1 to 1, shade from -1 to 1, and the centre of the shape across and along
     */
    private void tuft(DetailMaterial m, float u, float v, float w, float h, float[] out) {
        int columns = Math.max(1, Math.round(w / m.tuftAcross));
        int rows = Math.max(2, 2 * Math.round(h / m.tuftAlong / 2f));
        float a = w / columns;
        float b = h / rows;
        float length = b * 2.3f;
        int row = (int) Math.floor(v / b);
        for (int r = row - 3; r <= row; r++) {
            float offset = (r & 1) == 0 ? 0f : 0.5f;
            int column = (int) Math.floor(u / a - offset);
            float bestEdge = 1f;
            for (int c = column - 1; c <= column + 1; c++) {
                int hc = Math.floorMod(c, columns);
                int hr = Math.floorMod(r, rows);
                float center = (c + 0.5f + offset + m.tuftJitter * (hash(hc, hr, seed + 1) - 0.5f)) * a;
                float root = (r + m.tuftJitter * (hash(hc, hr, seed + 2) - 0.5f)) * b;
                float t = (v - root) / length;
                if (t < 0f || t >= 1f) {
                    continue;
                }
                float end = Math.max(0f, (t - 0.55f) / 0.45f);
                float half = a * 0.68f * (1f - m.tuftTip * t) * (float) Math.sqrt(1f - end * end);
                float edge = Math.abs(u - center) / Math.max(1.0e-4f, half);
                if (edge < bestEdge) {
                    bestEdge = edge;
                    float ridge = m.tuftRidge * Math.max(0f, 1f - Math.abs(u - center) / (a * 0.12f));
                    out[0] = 1.3f * t - 0.55f * edge * edge - 0.15f + ridge;
                    out[1] = hash(hc, hr, seed + 3) * 2f - 1f;
                    out[2] = center;
                    out[3] = root + length * 0.5f;
                }
            }
            if (bestEdge < 1f) {
                return;
            }
        }
        out[0] = -0.7f;
        out[1] = 0f;
        out[2] = u;
        out[3] = v;
    }

    /** White noise smeared along the surface direction, root to tip, with unit deviation. */
    private float[] buildFibres(DetailMaterial m, float unit) {
        float w = width * unit;
        float h = height * unit;
        int pixels = width * height;
        float[] noise = new float[pixels];
        float cell = Math.max(unit, m.fibreWidth);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                noise[y * width + x] = noise((x + 0.5f) * unit, (y + 0.5f) * unit, w, h, cell, 41);
            }
        }
        float[] out = new float[pixels];
        int steps = Math.max(2, Math.round(m.fibreLength / unit));
        double sum = 0;
        double squares = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float px = x;
                float py = y;
                float total = 0f;
                float bend = noise((x + 0.5f) * unit, (y + 0.5f) * unit, w, h, 6f, 11) * m.swirl * 0.5f;
                for (int s = 0; s < steps; s++) {
                    int ix = Math.floorMod(Math.round(px), width);
                    int iy = Math.floorMod(Math.round(py), height);
                    total += noise[iy * width + ix] * (1f - (float) s / steps);
                    px -= m.across ? 1f : bend;
                    py -= m.across ? bend : 1f;
                }
                out[y * width + x] = total;
                sum += total;
                squares += total * total;
            }
        }
        float mean = (float) (sum / pixels);
        float deviation = (float) Math.sqrt(Math.max(1.0e-9, squares / pixels - mean * (double) mean));
        for (int i = 0; i < pixels; i++) {
            out[i] = clamp((out[i] - mean) / (1.6f * deviation), -1f, 1f);
        }
        return out;
    }

    /** Rounded cells with a crease where they meet, -1 in the crease. */
    private float cells(float u, float v, float w, float h, float size) {
        int columns = Math.max(1, Math.round(w / size));
        int rows = Math.max(1, Math.round(h / size));
        float gx = u / w * columns;
        float gy = v / h * rows;
        int cx = (int) Math.floor(gx);
        int cy = (int) Math.floor(gy);
        float first = 9f;
        float second = 9f;
        for (int y = cy - 1; y <= cy + 1; y++) {
            for (int x = cx - 1; x <= cx + 1; x++) {
                int hx = Math.floorMod(x, columns);
                int hy = Math.floorMod(y, rows);
                float dx = x + 0.15f + 0.7f * hash(hx, hy, seed + 51) - gx;
                float dy = y + 0.15f + 0.7f * hash(hx, hy, seed + 52) - gy;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                if (d < first) {
                    second = first;
                    first = d;
                } else if (d < second) {
                    second = d;
                }
            }
        }
        return smooth(Math.min(1f, (second - first) * 2.6f)) * 1.4f - 1f;
    }

    /** Domes scattered over the surface, each wound into a spiral. */
    private float curls(float u, float v, float w, float h, float size) {
        int columns = Math.max(1, Math.round(w / size));
        int rows = Math.max(1, Math.round(h / size));
        float gx = u / w * columns;
        float gy = v / h * rows;
        int cx = (int) Math.floor(gx);
        int cy = (int) Math.floor(gy);
        float best = -1f;
        for (int y = cy - 1; y <= cy + 1; y++) {
            for (int x = cx - 1; x <= cx + 1; x++) {
                int hx = Math.floorMod(x, columns);
                int hy = Math.floorMod(y, rows);
                float dx = gx - (x + hash(hx, hy, seed + 71));
                float dy = gy - (y + hash(hx, hy, seed + 72));
                float radius = 0.75f + 0.45f * hash(hx, hy, seed + 73);
                float d = (float) Math.sqrt(dx * dx + dy * dy) / radius;
                if (d >= 1f) {
                    continue;
                }
                float turn = hash(hx, hy, seed + 74) * 6.2832f;
                float spiral = (float) StrictMath.cos(StrictMath.atan2(dy, dx) + turn + 8f * d);
                best = Math.max(best, 1.6f * (float) Math.sqrt(1f - d * d) - 1f + 0.35f * spiral * d);
            }
        }
        return best;
    }

    /** Over-under threads of a plain weave. */
    private float weave(float u, float v, float w, float h, float size) {
        int columns = Math.max(2, 2 * Math.round(w / size / 2f));
        int rows = Math.max(2, 2 * Math.round(h / size / 2f));
        float gx = u / w * columns;
        float gy = v / h * rows;
        int cx = (int) Math.floor(gx);
        int cy = (int) Math.floor(gy);
        float fx = (gx - cx) * 2f - 1f;
        float fy = (gy - cy) * 2f - 1f;
        boolean over = ((cx + cy) & 1) == 0;
        float acrossThread = over ? fx : fy;
        float alongThread = over ? fy : fx;
        float wear = hash(Math.floorMod(cx, columns), Math.floorMod(cy, rows), seed + 61) * 0.4f;
        return 1f - 1.1f * acrossThread * acrossThread - 0.6f * alongThread * alongThread - wear;
    }

    // ---- colour ----

    /** Colour at a source position, blended between close source texels of the same class. */
    private void sampleColor(DetailMaterial[] classes, DetailMaterial material, int own, int x, int y,
                             float colorX, float colorY, float[] rgb) {
        int center = texelAt(colorX, colorY);
        if (center != own && contrast(center, own) > SHARP_CONTRAST) {
            // Two parts of a layout, or a stripe: frays the edge without carrying it a whole texel away.
            colorX = (x + 0.5f) / scale + (colorX - (x + 0.5f) / scale) * 0.4f;
            colorY = (y + 0.5f) / scale + (colorY - (y + 0.5f) / scale) * 0.4f;
            center = texelAt(colorX, colorY);
        }
        if (!opaque(center) || classes[center] != material || marks != null && marks[center] != marks[own]) {
            center = own;
            colorX = (x + 0.5f) / scale;
            colorY = (y + 0.5f) / scale;
        }
        int cr = source[center * 4] & 0xFF;
        int cg = source[center * 4 + 1] & 0xFF;
        int cb = source[center * 4 + 2] & 0xFF;
        rgb[0] = cr;
        rgb[1] = cg;
        rgb[2] = cb;
        if (material.soft <= 0f || !opaque(center)) {
            return;
        }
        float gx = colorX - 0.5f;
        float gy = colorY - 0.5f;
        int x0 = (int) Math.floor(gx);
        int y0 = (int) Math.floor(gy);
        float fx = gx - x0;
        float fy = gy - y0;
        float total = 0f;
        float r = 0f;
        float g = 0f;
        float b = 0f;
        for (int k = 0; k < 4; k++) {
            int sx = x0 + (k & 1);
            int sy = y0 + (k >> 1);
            int texel = Math.floorMod(sy, sourceH) * sourceW + Math.floorMod(sx, sourceW);
            if (!opaque(texel) || classes[texel] != material) {
                continue;
            }
            int tr = source[texel * 4] & 0xFF;
            int tg = source[texel * 4 + 1] & 0xFF;
            int tb = source[texel * 4 + 2] & 0xFF;
            float d = ((tr - cr) * (tr - cr) + (tg - cg) * (tg - cg) + (tb - cb) * (tb - cb))
                    / (BLEND_DISTANCE * BLEND_DISTANCE);
            float weight = ((k & 1) == 0 ? 1f - fx : fx) * ((k >> 1) == 0 ? 1f - fy : fy) / (1f + d * d);
            total += weight;
            r += tr * weight;
            g += tg * weight;
            b += tb * weight;
        }
        if (total > 0f) {
            rgb[0] += (r / total - cr) * material.soft;
            rgb[1] += (g / total - cg) * material.soft;
            rgb[2] += (b / total - cb) * material.soft;
        }
    }

    private int texelAt(float x, float y) {
        return Math.floorMod((int) Math.floor(y), sourceH) * sourceW + Math.floorMod((int) Math.floor(x), sourceW);
    }

    private int contrast(int a, int b) {
        int sum = 0;
        for (int c = 0; c < 3; c++) {
            sum += Math.abs((source[a * 4 + c] & 0xFF) - (source[b * 4 + c] & 0xFF));
        }
        return sum;
    }

    private boolean opaque(int texel) {
        return (source[texel * 4 + 3] & 0xFF) >= 128;
    }

    /** Scales each channel until the visible texels average what the source's do; repeated because of clipping. */
    private void matchMeanColor(byte[] albedo) {
        double[] want = meanColor(source);
        for (int pass = 0; pass < 6; pass++) {
            double[] have = meanColor(albedo);
            boolean close = true;
            for (int c = 0; c < 3; c++) {
                close &= Math.abs(have[c] - want[c]) < Math.max(0.4, want[c] * MEAN_TOLERANCE);
            }
            if (close) {
                return;
            }
            for (int c = 0; c < 3; c++) {
                float gain = have[c] < 1 ? 1f : (float) (want[c] / have[c]);
                for (int i = c; i < albedo.length; i += 4) {
                    if ((albedo[i - c + 3] & 0xFF) > 0) {
                        albedo[i] = (byte) toByte((albedo[i] & 0xFF) * gain);
                    }
                }
            }
        }
    }

    /** Alpha-weighted mean of each colour channel, 0 to 255. */
    static double[] meanColor(byte[] rgba) {
        double[] mean = new double[3];
        double weight = 0;
        for (int i = 0; i < rgba.length; i += 4) {
            int a = rgba[i + 3] & 0xFF;
            weight += a;
            for (int c = 0; c < 3; c++) {
                mean[c] += (rgba[i + c] & 0xFF) * (double) a;
            }
        }
        for (int c = 0; c < 3; c++) {
            mean[c] /= Math.max(1, weight);
        }
        return mean;
    }

    // ---- normals ----

    private byte[] buildNormals(DetailMaterial[] classes, float[] heights) {
        byte[] normal = new byte[width * height * 4];
        // Heights are in block texels, so slopes are too.
        float perTexel = scale * density * 0.5f;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x;
                float nx = 0f;
                float ny = 0f;
                if (classes[(y / scale) * sourceW + x / scale] != null) {
                    float dx = (at(classes, heights, x + 1, y, i) - at(classes, heights, x - 1, y, i)) * perTexel;
                    float dy = (at(classes, heights, x, y + 1, i) - at(classes, heights, x, y - 1, i)) * perTexel;
                    float slope = (float) Math.sqrt(dx * dx + dy * dy);
                    // Rolls off instead of clipping, so a deep step keeps its direction.
                    float limit = 1f / (1f + slope / MAX_SLOPE);
                    dx *= limit;
                    dy *= limit;
                    float inverse = 1f / (float) Math.sqrt(1f + dx * dx + dy * dy);
                    nx = -dx * inverse;
                    ny = -dy * inverse;
                }
                float nz = (float) Math.sqrt(Math.max(0f, 1f - nx * nx - ny * ny));
                normal[i * 4] = (byte) toByte(nx * 127f + 128f);
                normal[i * 4 + 1] = (byte) toByte(ny * 127f + 128f);
                normal[i * 4 + 2] = (byte) toByte(nz * 127f + 128f);
                normal[i * 4 + 3] = (byte) 255;
            }
        }
        return normal;
    }

    /** A neighbour's height, or the texel's own where the neighbour is cut out or left alone. */
    private float at(DetailMaterial[] classes, float[] heights, int x, int y, int own) {
        int wx = Math.floorMod(x, width);
        int wy = Math.floorMod(y, height);
        int texel = (wy / scale) * sourceW + wx / scale;
        return opaque(texel) && classes[texel] != null ? heights[wy * width + wx] : heights[own];
    }

    // ---- noise ----

    /** Smooth noise from -1 to 1 that repeats over {@code w} by {@code h}. */
    private float noise(float u, float v, float w, float h, float size, int salt) {
        int columns = Math.max(1, Math.round(w / size));
        int rows = Math.max(1, Math.round(h / size));
        float gx = u / w * columns;
        float gy = v / h * rows;
        int x0 = (int) Math.floor(gx);
        int y0 = (int) Math.floor(gy);
        float fx = smooth(gx - x0);
        float fy = smooth(gy - y0);
        int xa = Math.floorMod(x0, columns);
        int xb = Math.floorMod(x0 + 1, columns);
        int ya = Math.floorMod(y0, rows);
        int yb = Math.floorMod(y0 + 1, rows);
        float top = hash(xa, ya, seed + salt) * (1f - fx) + hash(xb, ya, seed + salt) * fx;
        float bottom = hash(xa, yb, seed + salt) * (1f - fx) + hash(xb, yb, seed + salt) * fx;
        return (top * (1f - fy) + bottom * fy) * 2f - 1f;
    }

    /** Uniform value from 0 to 1. */
    private static float hash(int x, int y, int salt) {
        int n = x * 0x27D4EB2D ^ y * 0x165667B1 ^ salt * 0x9E3779B1;
        n = (n ^ (n >>> 15)) * 0x85EBCA6B;
        n = (n ^ (n >>> 13)) * 0xC2B2AE35;
        n ^= n >>> 16;
        return (n >>> 8) * (1f / (1 << 24));
    }

    private static float smooth(float t) {
        return t * t * (3f - 2f * t);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int toByte(float value) {
        return Math.max(0, Math.min(255, Math.round(value)));
    }
}
