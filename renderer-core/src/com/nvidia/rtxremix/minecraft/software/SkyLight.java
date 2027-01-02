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
    /** The sky the picture shows, straight up and at the horizon. */
    final float[] top = new float[3];
    final float[] low = new float[3];
    /** The glow around the drawn sun or moon, and the way to it. */
    final float[] glow = new float[3];
    final float[] disc = new float[3];
    /** How much of the picture's sky is this one and not Minecraft's, 0 to 1. */
    float share;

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
        float strength = day ? 2.7f * smooth(-0.03f, 0.12f, up) * (0.12f + 0.88f * clear)
                : smooth(0.03f, 0.2f, up) * (0.35f + 0.65f * frame.moonBrightness) * (0.2f + 0.8f * clear);
        float high = smooth(0, 0.4f, up);
        float[] setting = day ? new float[] {1.0f, 0.46f, 0.17f} : new float[] {0.170f, 0.230f, 0.380f};
        float[] noon = day ? new float[] {1.0f, 0.87f, 0.64f} : setting;
        float floor = 0.004f + 0.012f * frame.brightness;
        for (int i = 0; i < 3; i++) {
            float sky = linear(frame.skyColor[i]);
            float fog = linear(frame.fogColor[i]);
            float night = i == 2 ? 0.080f : i == 1 ? 0.046f : 0.034f;
            if (frame.hasSkyLight) {
                sun[i] = strength * (setting[i] + (noon[i] - setting[i]) * high);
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
        picture(frame, x, y, clear, day);
    }

    private void picture(SoftwareFrame frame, float x, float y, float clear, boolean day) {
        float[] deep = {0.30f, 0.46f, 0.52f};
        float[] pale = {0.44f, 0.66f, 0.92f};
        float[] nightTop = {0.005f, 0.011f, 0.030f};
        float[] nightLow = {0.011f, 0.021f, 0.042f};
        float[] noon = {0.90f, 0.80f, 0.62f};
        float[] setting = {1.50f, 0.80f, 0.27f};
        float[] moon = {0.030f, 0.042f, 0.060f};
        float dark = 1 - smooth(-0.15f, 0.2f, y);
        float dusk = 1 - smooth(0.1f, 0.5f, Math.abs(y));
        // Minecraft's sky colour carries the biome, the hour and the weather; a plain one is 0.39 green.
        float light = Math.min(1.2f, linear(frame.skyColor[1]) / 0.39f);
        float grey = (linear(frame.skyColor[0]) + linear(frame.skyColor[1]) + linear(frame.skyColor[2])) / 3;
        for (int i = 0; i < 3; i++) {
            float sky = linear(frame.skyColor[i]);
            top[i] = clear * sky * deep[i] + (1 - clear) * (0.3f * sky + 0.3f * grey) + dark * nightTop[i];
            low[i] = light * (clear * pale[i] + (1 - clear) * 0.45f) + dark * nightLow[i];
            glow[i] = clear * (day ? smooth(-0.03f, 0.1f, y) * (noon[i] + (setting[i] - noon[i]) * dusk)
                    : frame.moonBrightness * moon[i]);
        }
        disc[0] = day ? x : -x;
        disc[1] = day ? y : -y;
        float end = Math.min(frame.fogRange[1], frame.fogRange[3]);
        share = frame.hasSkyLight && !frame.cameraInWater ? smooth(16, 40, end) : 0;
    }

    private static float linear(float displayed) {
        return (float) Math.pow(Math.max(0, displayed), 2.2);
    }

    private static float smooth(float from, float to, float value) {
        float t = Math.max(0, Math.min(1, (value - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }
}
