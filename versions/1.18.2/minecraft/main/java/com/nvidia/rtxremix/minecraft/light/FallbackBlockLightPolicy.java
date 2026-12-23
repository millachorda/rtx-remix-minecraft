/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.light;

/**
 * Pure decisions behind the built-in "other light blocks" rule: which block
 * states get a generic analytic sphere, and where that sphere sits.
 *
 * <p>The rule exists so a light-emitting block nobody wrote a rule for (a
 * modded lamp, a copper lantern) still lights its surroundings instead of
 * glowing only through its emissive texels. It is a fallback: any other rule
 * matching the state, built-in or from a resource pack, wins outright.
 */
final class FallbackBlockLightPolicy {
    /** Dimmer blocks read fine through their emissive texture alone. */
    static final int MIN_LIGHT_LEVEL = 7;
    /** How far the sphere pokes out past the shape's narrowest half-extent. */
    static final float RADIUS_MARGIN = 1.0f / 16.0f;
    static final float MIN_RADIUS = 0.08f;
    static final float MAX_RADIUS = 0.3f;
    /** Sphere for a block whose shape has no usable bounds. */
    static final float DEFAULT_RADIUS = 0.2f;

    private FallbackBlockLightPolicy() {}

    /**
     * @param lightEmission  the state's vanilla light level
     * @param liquid         the block is a fluid block (water or lava source/flow)
     * @param fire           the block is fire, which has its own flame handling
     * @param solidRender    the state is a full opaque cube, which already emits
     *                       from its faces and would occlude a sphere inside it
     * @param ownsLight      the block is excluded: it owns its light elsewhere
     *                       or deliberately casts none to keep the light list small
     */
    static boolean eligible(int lightEmission, boolean liquid, boolean fire,
                            boolean solidRender, boolean ownsLight) {
        return lightEmission >= MIN_LIGHT_LEVEL
                && !liquid
                && !fire
                && !solidRender
                && !ownsLight;
    }

    /**
     * Sphere centred on the shape's bounds, in block-local space, sized to
     * reach just past the shape's narrowest side so housing faces never
     * enclose it completely.
     *
     * @return {@code {x, y, z, radius}}
     */
    static float[] sphere(double minX, double minY, double minZ,
                          double maxX, double maxY, double maxZ) {
        if (!(maxX > minX && maxY > minY && maxZ > minZ)) {
            return new float[]{0.5f, 0.5f, 0.5f, DEFAULT_RADIUS};
        }
        float x = clamp01((float) ((minX + maxX) * 0.5));
        float y = clamp01((float) ((minY + maxY) * 0.5));
        float z = clamp01((float) ((minZ + maxZ) * 0.5));
        float minHalfExtent = (float) (Math.min(maxX - minX, Math.min(maxY - minY, maxZ - minZ)) * 0.5);
        float radius = Math.max(MIN_RADIUS, Math.min(MAX_RADIUS, minHalfExtent + RADIUS_MARGIN));
        return new float[]{x, y, z, radius};
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }
}
