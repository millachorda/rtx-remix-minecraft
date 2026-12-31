/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.logic;

/**
 * How dazzled the player is by looking at the sun: the strength of
 * {@code confs/sun_glare.conf}.
 *
 * <p>The target is how straight the camera looks at the sun, how much of the sun
 * is in the open, how high it stands and how clear the weather is. The eye
 * dazzles quickly, gets used to it over a few seconds, and recovers slowly once
 * it looks away. Both directions are rate limited, so running past a row of
 * trees with the sun behind them cannot make the picture flash.
 *
 * <p>Render thread only, apart from the setting.
 */
public final class SunGlare {

    public static final int DEFAULT_PERCENT = 60;

    /** Whether the segment from the camera towards a direction meets no block. */
    public interface OpenSky {
        boolean isOpen(float directionX, float directionY, float directionZ);
    }

    /** Beyond this angle from the sun there is no glare at all; within the inner one it is full. */
    private static final float OUTER_COS = (float) Math.cos(Math.toRadians(35.0));
    private static final float INNER_COS = (float) Math.cos(Math.toRadians(4.0));
    /** Moonlight at its strongest, against the sun at noon. */
    static final float MOON_SHARE = 0.10f;
    /** What the glare settles to while the eye stays on the sun. */
    static final float ADAPTED_SHARE = 0.6f;
    static final float MAX_RISE_PER_SECOND = 5.0f;
    static final float MAX_FALL_PER_SECOND = 0.4f;
    private static final float DAZZLE_SECONDS = 0.10f;
    private static final float RECOVER_SECONDS = 1.3f;
    private static final float ADAPT_SECONDS = 2.0f;
    private static final float UNADAPT_SECONDS = 4.0f;
    private static final float SETTLED = 1.0e-3f;
    /** Rays spread over a disc a little wider than the sun, so an edge covers it gradually. */
    private static final float[][] RAY_OFFSETS = {
        {0f, 0f}, {0.03f, 0f}, {-0.03f, 0f}, {0f, 0.03f}, {0f, -0.03f}};

    private static volatile int percent = DEFAULT_PERCENT;

    private final boolean[] open = new boolean[RAY_OFFSETS.length];
    private int nextRay;
    private float dazzle;
    private float adaptation;
    private float strength;

    public static int getPercent() {
        return percent;
    }

    public static void setPercent(int value) {
        percent = Math.max(0, Math.min(100, value));
    }

    /**
     * Advances one frame and returns the profile strength, 0 to 1.
     *
     * @param sun     direction to the sun; the moon stands opposite
     * @param hasSky  whether the dimension has a sun at all
     */
    public float advance(float deltaSeconds, float forwardX, float forwardY, float forwardZ,
                         float[] sun, boolean hasSky, float rain, OpenSky sky) {
        float target = 0f;
        if (percent > 0 && hasSky) {
            float facing = forwardX * sun[0] + forwardY * sun[1] + forwardZ * sun[2];
            boolean moon = facing < 0f;
            float side = moon ? -1f : 1f;
            float power = look(Math.abs(facing)) * brightness(side * sun[1], rain);
            if (moon) power *= MOON_SHARE;
            if (power > 0f) {
                target = percent / 100f * power * visible(side * sun[0], side * sun[1], side * sun[2], sky);
            }
        }
        return follow(target, Math.max(0f, Math.min(0.25f, deltaSeconds)));
    }

    /** 0 outside the glare's cone, 1 looking straight at the light. */
    static float look(float cosine) {
        float t = smooth((cosine - OUTER_COS) / (INNER_COS - OUTER_COS));
        return t * t;
    }

    /** By height above the horizon and weather: weaker low down, gone in the rain. */
    static float brightness(float height, float rain) {
        float up = smooth((height + 0.04f) / 0.10f);
        float high = 0.55f + 0.45f * smooth(height / 0.5f);
        return up * high * (1f - Math.max(0f, Math.min(1f, rain)));
    }

    /** The open share of the light's disc: one ray a frame, remembering the last of each. */
    private float visible(float x, float y, float z, OpenSky sky) {
        // Two directions across the light; it never stands exactly on the X axis' pole.
        float flat = (float) Math.sqrt(y * y + z * z);
        float ux = 0f;
        float uy = flat < 1e-4f ? 1f : z / flat;
        float uz = flat < 1e-4f ? 0f : -y / flat;
        float vx = y * uz - z * uy;
        float vy = z * ux - x * uz;
        float vz = x * uy - y * ux;
        float[] offset = RAY_OFFSETS[nextRay];
        open[nextRay] = sky.isOpen(
                x + ux * offset[0] + vx * offset[1],
                y + uy * offset[0] + vy * offset[1],
                z + uz * offset[0] + vz * offset[1]);
        nextRay = (nextRay + 1) % open.length;
        int count = 0;
        for (boolean ray : open) {
            if (ray) count++;
        }
        return (float) count / open.length;
    }

    /** The eye's answer to a target it is shown for {@code dt} seconds. */
    float follow(float target, float dt) {
        dazzle += (target - dazzle) * ease(dt, target > dazzle ? DAZZLE_SECONDS : RECOVER_SECONDS);
        adaptation += (dazzle - adaptation) * ease(dt, dazzle > adaptation ? ADAPT_SECONDS : UNADAPT_SECONDS);
        float wanted = Math.max(0f, dazzle - (1f - ADAPTED_SHARE) * adaptation);
        float step = Math.max(-MAX_FALL_PER_SECOND * dt, Math.min(MAX_RISE_PER_SECOND * dt, wanted - strength));
        strength += step;
        if (target == 0f && strength < SETTLED) {
            strength = 0f;
        }
        return strength;
    }

    private static float ease(float dt, float seconds) {
        return 1f - (float) Math.exp(-dt / seconds);
    }

    private static float smooth(float t) {
        float c = Math.max(0f, Math.min(1f, t));
        return c * c * (3f - 2f * c);
    }
}
