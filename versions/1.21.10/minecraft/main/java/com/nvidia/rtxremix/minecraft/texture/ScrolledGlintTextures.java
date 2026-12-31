/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.nvidia.rtxremix.minecraft.entity.EntityTextureSource;
import com.nvidia.rtxremix.minecraft.entity.GlintUv;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.Util;
import org.jetbrains.annotations.Nullable;

/**
 * The glint textures as the enchantment-glint overlay samples them this frame.
 *
 * <p>Vanilla's time-driven glint scroll is a translation of a tiling texture, so it is
 * applied here, by resampling the glint texture shifted by this frame's offset (see
 * {@link GlintUv}). Each texture gets a synthetic id with no resource behind it, so the
 * entity submitter builds its material from {@link #snapshot} and, like a map or a skin,
 * refreshes the texture in place whenever the version advances: at most once a frame,
 * and only for textures something on screen samples.
 *
 * <p>Two kinds:
 * <ul>
 *   <li>{@link #scrolledId}: the glint texture itself, scrolled. The overlay's mesh
 *       carries the rotated and scaled glint coordinates. Used over surfaces with no
 *       holes, where the glint covers the whole surface as vanilla's does.</li>
 *   <li>{@link #maskedId}: the glint as it falls on one surface texture, in that
 *       texture's own coordinates and with its coverage. Vanilla draws the glint only
 *       where the surface fragment survives its alpha test, so over a cutout surface
 *       (chainmail, armor with holes) the overlay keeps the surface's UVs and this
 *       texture carries the rotation, scale and scroll, and is transparent wherever the
 *       surface is. Built at the surface's resolution, capped at
 *       {@link #MAX_MASK_SIZE} a side.</li>
 * </ul>
 *
 * <p>Render thread only. A frame's resample writes into one array and one snapshot per
 * texture, which the submitter reads before the next.
 */
public final class ScrolledGlintTextures {

    private static final String NAMESPACE = "rtxremix";
    private static final String SCROLLED_PREFIX = "scrolled_glint/";
    private static final String MASKED_PREFIX = "masked_glint/";
    /** Offsets are quantised to this fraction of a glint texel, so a still glint uploads nothing. */
    private static final float SUBTEXEL_STEPS = 16.0F;
    /** Largest side of a masked glint texture; larger surfaces are sampled down to it. */
    static final int MAX_MASK_SIZE = 256;
    /** Vanilla discards a cutout fragment below this alpha, out of 255. */
    private static final int CUTOUT_ALPHA = 26;

    private record MaskKey(ResourceLocation glint, ResourceLocation surface, float scale) {}

    private static final Map<ResourceLocation, ResourceLocation> SCROLLED_IDS = new HashMap<>();
    private static final Map<MaskKey, ResourceLocation> MASKED_IDS = new HashMap<>();
    private static final Map<ResourceLocation, MaskKey> MASK_KEYS = new HashMap<>();
    /** Loaded glint textures, by resource id. */
    private static final Map<ResourceLocation, Source> SOURCES = new HashMap<>();
    /** Per-frame textures, by synthetic id. */
    private static final Map<ResourceLocation, Output> OUTPUTS = new HashMap<>();
    private static long nextVersion = 1L;

    private ScrolledGlintTextures() {}

    /** The id the plain overlay of {@code glintTexture} is drawn with. */
    public static ResourceLocation scrolledId(ResourceLocation glintTexture) {
        return SCROLLED_IDS.computeIfAbsent(glintTexture, id -> ResourceLocation.fromNamespaceAndPath(
                NAMESPACE, SCROLLED_PREFIX + id.getNamespace() + "/" + id.getPath()));
    }

    /**
     * The id of {@code glintTexture} as it falls on {@code surfaceTexture} at glint scale
     * {@code scale}, masked by the surface's coverage.
     */
    public static ResourceLocation maskedId(ResourceLocation glintTexture, ResourceLocation surfaceTexture, float scale) {
        MaskKey key = new MaskKey(glintTexture, surfaceTexture, scale);
        ResourceLocation id = MASKED_IDS.get(key);
        if (id == null) {
            id = ResourceLocation.fromNamespaceAndPath(NAMESPACE, MASKED_PREFIX + MASKED_IDS.size());
            MASKED_IDS.put(key, id);
            MASK_KEYS.put(id, key);
        }
        return id;
    }

    public static boolean isScrolledId(ResourceLocation id) {
        return NAMESPACE.equals(id.getNamespace())
                && (id.getPath().startsWith(SCROLLED_PREFIX) || id.getPath().startsWith(MASKED_PREFIX));
    }

    /**
     * This frame's pixels for a {@link #scrolledId} or {@link #maskedId}, or null for any
     * other id and for a glint texture the resources do not hold. The snapshot is reused
     * from frame to frame.
     */
    public static EntityTextureSource.@Nullable DynamicTextureSnapshot snapshot(ResourceLocation id) {
        if (!isScrolledId(id)) return null;
        Output output = OUTPUTS.get(id);
        if (output == null) {
            output = createOutput(id);
            OUTPUTS.put(id, output);
        }
        if (output.glint == null) return null;

        Options options = Minecraft.getInstance().options;
        long millis = GlintUv.glintMillis(Util.getMillis(), options.glintSpeed().get());
        float offsetU = GlintUv.scrollU(millis);
        float offsetV = GlintUv.scrollV(millis);
        float strength = options.glintStrength().get().floatValue();
        Source glint = output.glint;
        long key = quantisedKey(offsetU * glint.width, offsetV * glint.height, strength);
        if (output.snapshot == null || key != output.key) {
            if (output.mask == null) {
                GlintUv.scrollGlint(glint.rgba, glint.width, glint.height,
                        offsetU, offsetV, strength, output.rgba);
            } else {
                GlintUv.maskedGlint(glint.rgba, glint.width, glint.height,
                        output.mask, output.width, output.height, output.scale,
                        offsetU, offsetV, strength, output.rgba);
            }
            output.key = key;
            if (output.snapshot == null) {
                output.snapshot = new EntityTextureSource.DynamicTextureSnapshot(
                        output.rgba, output.width, output.height, nextVersion++);
            } else {
                output.snapshot.set(output.rgba, output.width, output.height, nextVersion++);
            }
        }
        return output.snapshot;
    }

    /** Drops loaded textures; a resource reload may have replaced them. Ids stay valid. */
    public static void invalidate() {
        SOURCES.clear();
        OUTPUTS.clear();
    }

    static long quantisedKey(float shiftTexelsU, float shiftTexelsV, float strength) {
        long u = Math.round(shiftTexelsU * SUBTEXEL_STEPS);
        long v = Math.round(shiftTexelsV * SUBTEXEL_STEPS);
        long s = Math.round(strength * 1000.0F);
        return (u * 0x9E3779B97F4A7C15L) ^ (v * 0xC2B2AE3D27D4EB4FL) ^ s;
    }

    private static Output createOutput(ResourceLocation id) {
        Output output = new Output();
        MaskKey mask = MASK_KEYS.get(id);
        ResourceLocation glintId = mask != null ? mask.glint() : scrolledSource(id);
        Source glint = glintId == null ? null : source(glintId);
        if (glint == null) return output;
        output.glint = glint;
        if (mask == null) {
            output.width = glint.width;
            output.height = glint.height;
        } else {
            Source surface = surfaceSource(mask.surface());
            int width = surface == null ? 64 : Math.min(surface.width, MAX_MASK_SIZE);
            int height = surface == null ? 64 : Math.min(surface.height, MAX_MASK_SIZE);
            output.width = width;
            output.height = height;
            output.scale = mask.scale();
            output.mask = coverage(surface, width, height);
        }
        output.rgba = new byte[output.width * output.height * 4];
        return output;
    }

    /** The resource a {@link #scrolledId} was made from. */
    private static @Nullable ResourceLocation scrolledSource(ResourceLocation scrolledId) {
        String path = scrolledId.getPath();
        if (!path.startsWith(SCROLLED_PREFIX)) return null;
        path = path.substring(SCROLLED_PREFIX.length());
        int slash = path.indexOf('/');
        return slash <= 0 ? null : ResourceLocation.tryBuild(path.substring(0, slash), path.substring(slash + 1));
    }

    /**
     * Whether each texel of a {@code width} x {@code height} sampling of the surface
     * survives vanilla's cutout test; all covered when the surface could not be read.
     */
    static boolean[] coverage(@Nullable Source surface, int width, int height) {
        boolean[] covered = new boolean[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (surface == null) {
                    covered[y * width + x] = true;
                    continue;
                }
                int sx = Math.min(surface.width - 1, (int) ((x + 0.5f) * surface.width / width));
                int sy = Math.min(surface.height - 1, (int) ((y + 0.5f) * surface.height / height));
                covered[y * width + x] = (surface.rgba[(sy * surface.width + sx) * 4 + 3] & 0xFF) >= CUTOUT_ALPHA;
            }
        }
        return covered;
    }

    private static @Nullable Source source(ResourceLocation resourceId) {
        Source source = SOURCES.get(resourceId);
        if (source == null && !SOURCES.containsKey(resourceId)) {
            source = load(resourceId);
            SOURCES.put(resourceId, source);
        }
        return source;
    }

    /** A surface texture from the resources, or, for a downloaded or generated one, its upload. */
    private static @Nullable Source surfaceSource(ResourceLocation surfaceId) {
        Source source = source(surfaceId);
        if (source != null) return source;
        DynamicTextureCache.Pixels pixels = DynamicTextureCache.get(surfaceId);
        if (pixels == null) return null;
        Source dynamic = new Source();
        dynamic.rgba = pixels.data();
        dynamic.width = pixels.width();
        dynamic.height = pixels.height();
        return dynamic;
    }

    private static @Nullable Source load(ResourceLocation resourceId) {
        Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(resourceId);
        if (resource.isEmpty()) return null;
        try (InputStream stream = resource.get().open(); NativeImage image = NativeImage.read(stream)) {
            int width = image.getWidth();
            int height = image.getHeight();
            byte[] rgba = new byte[width * height * 4];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int argb = image.getPixel(x, y);
                    int i = (y * width + x) * 4;
                    rgba[i] = (byte) (argb >> 16);
                    rgba[i + 1] = (byte) (argb >> 8);
                    rgba[i + 2] = (byte) argb;
                    rgba[i + 3] = (byte) (argb >>> 24);
                }
            }
            Source source = new Source();
            source.rgba = rgba;
            source.width = width;
            source.height = height;
            return source;
        } catch (Exception e) {
            return null;
        }
    }

    static final class Source {
        byte[] rgba;
        int width;
        int height;
    }

    private static final class Output {
        @Nullable Source glint;
        boolean @Nullable [] mask;
        float scale;
        byte[] rgba;
        int width;
        int height;
        long key;
        EntityTextureSource.@Nullable DynamicTextureSnapshot snapshot;
    }
}
