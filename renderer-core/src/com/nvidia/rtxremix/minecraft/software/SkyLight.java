/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

/** Linear light colours for a moment of the day. 1 lights a white block to the picture's white. */
final class SkyLight {
    private static final float TILT_SIN = 0.34f;
    private static final float TILT_COS = 0.94f;

    /** Towards the sun, or towards the moon once the sun is down. */
    final float[] direction = new float[3];
    final float[] sun = new float[3];
    final float[] zenith = new float[3];
    final float[] horizon = new float[3];
    final float[] ambient = new float[3];

    void update(SoftwareFrame frame) {
        // Minecraft turns the sun around the north-south axis: up at 0, west at a quarter turn.
        float x = (float) -Math.sin(frame.sunAngle);
        float y = (float) Math.cos(frame.sunAngle);
        boolean day = y > -0.03f;
        float clear = 1 - Math.max(0, Math.min(1, frame.rain));
        direction[0] = (day ? x : -x) * TILT_COS;
        direction[1] = (day ? y : -y) * TILT_COS;
        // A little southwards of the drawn sun, so houses have a lit side and shadows a shape at noon.
        direction[2] = TILT_SIN;
        float up = direction[1] / TILT_COS;
        float strength = day ? 1.8f * smooth(-0.03f, 0.12f, up) * (0.12f + 0.88f * clear)
                : smooth(0.03f, 0.2f, up) * (0.35f + 0.65f * frame.moonBrightness) * (0.2f + 0.8f * clear);
        float high = smooth(0, 0.4f, up);
        float[] low = day ? new float[] {1.0f, 0.42f, 0.14f} : new float[] {0.055f, 0.070f, 0.125f};
        float[] top = day ? new float[] {1.0f, 0.93f, 0.80f} : low;
        float floor = 0.004f + 0.012f * frame.brightness;
        for (int i = 0; i < 3; i++) {
            float sky = linear(frame.skyColor[i]);
            float fog = linear(frame.fogColor[i]);
            float night = i == 2 ? 0.042f : i == 1 ? 0.024f : 0.020f;
            if (frame.hasSkyLight) {
                sun[i] = strength * (low[i] + (top[i] - low[i]) * high);
                float grey = (linear(frame.skyColor[0]) + linear(frame.skyColor[1]) + linear(frame.skyColor[2])) / 3;
                zenith[i] = 0.5f * (0.6f * sky + 0.4f * grey) + night;
                horizon[i] = 0.5f * (0.6f * fog + 0.4f * grey) + night;
                ambient[i] = floor;
            } else {
                sun[i] = 0;
                zenith[i] = 0.10f + 0.5f * fog;
                horizon[i] = zenith[i];
                ambient[i] = 0.06f + 0.10f * fog + floor;
            }
            ambient[i] += (0.8f - ambient[i]) * Math.max(0, Math.min(1, frame.nightVision));
        }
    }

    private static float linear(float displayed) {
        return (float) Math.pow(Math.max(0, displayed), 2.2);
    }

    private static float smooth(float from, float to, float value) {
        float t = Math.max(0, Math.min(1, (value - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }
}
