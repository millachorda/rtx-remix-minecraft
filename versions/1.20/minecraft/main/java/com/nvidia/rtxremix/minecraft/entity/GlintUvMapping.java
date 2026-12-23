/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.renderer.texture.UvMapping;
import org.jspecify.annotations.Nullable;

/**
 * The UV mapping of a cuboid part of a glint overlay: the mapping the cuboid was painted
 * with, then {@link GlintUv}'s rotation and scale.
 *
 * <p>A cuboid part carries no vertices, only its cuboid and the mapping its UVs go
 * through, and the submitter rebuilds its mesh from those when the pool misses. The
 * glint coordinates mix U and V, which no {@link UvMapping} can express, so
 * {@code RemixCapturingConsumer.emitCuboidGeometry} recognises this type and applies
 * the rotation itself; {@link #getU} and {@link #getV} only forward to the base mapping.
 *
 * <p>The submitter keys a cuboid mesh by the mapping's identity, so {@link #of} hands
 * out one instance per base mapping and scale for as long as anything holds it. The
 * cache holds its base mappings weakly and its instances only through weak references,
 * so neither a dropped sprite nor a dropped overlay is kept alive by it. Render thread
 * only.
 */
public final class GlintUvMapping implements UvMapping {

    private static final Map<UvMapping, List<WeakReference<GlintUvMapping>>> BY_BASE = new WeakHashMap<>();
    /** Mappings over a cuboid's own UVs: one per scale, a handful in all. */
    private static final List<GlintUvMapping> UNMAPPED = new ArrayList<>(3);

    private final @Nullable UvMapping base;
    private final float scale;

    private GlintUvMapping(@Nullable UvMapping base, float scale) {
        this.base = base;
        this.scale = scale;
    }

    /**
     * The glint mapping over {@code base}, which may itself be a glint mapping: a
     * replayed part already carries one, and is re-tagged with the same instance.
     */
    public static GlintUvMapping of(@Nullable UvMapping base, float scale) {
        if (base instanceof GlintUvMapping glint) {
            if (glint.scale == scale) return glint;
            base = glint.base;
        }
        if (base == null) {
            for (int i = 0, n = UNMAPPED.size(); i < n; i++) {
                GlintUvMapping mapping = UNMAPPED.get(i);
                if (mapping.scale == scale) return mapping;
            }
            GlintUvMapping mapping = new GlintUvMapping(null, scale);
            UNMAPPED.add(mapping);
            return mapping;
        }
        List<WeakReference<GlintUvMapping>> mappings = BY_BASE.get(base);
        if (mappings == null) {
            mappings = new ArrayList<>(1);
            BY_BASE.put(base, mappings);
        }
        for (int i = mappings.size() - 1; i >= 0; i--) {
            GlintUvMapping mapping = mappings.get(i).get();
            if (mapping == null) {
                mappings.remove(i);
            } else if (mapping.scale == scale && mapping.base == base) {
                return mapping;
            }
        }
        GlintUvMapping mapping = new GlintUvMapping(base, scale);
        mappings.add(new WeakReference<>(mapping));
        return mapping;
    }

    /** Forgets every mapping, after a resource reload has replaced the sprites they wrap. */
    public static void clear() {
        BY_BASE.clear();
        UNMAPPED.clear();
    }

    /** The mapping the cuboid was painted with, or null for its own UVs. */
    public @Nullable UvMapping base() {
        return base;
    }

    public float scale() {
        return scale;
    }

    @Override
    public float getU(float offset) {
        return base == null ? offset : base.getU(offset);
    }

    @Override
    public float getV(float offset) {
        return base == null ? offset : base.getV(offset);
    }
}
