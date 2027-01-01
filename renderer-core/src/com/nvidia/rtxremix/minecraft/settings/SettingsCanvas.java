/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

/** The drawing the settings screen needs, in GUI pixels; one adapter per Minecraft GUI API. */
public interface SettingsCanvas {

    /** Fills a rectangle; right and bottom are exclusive. */
    void fill(int left, int top, int right, int bottom, int argb);

    /** Draws one line of text without a shadow. */
    void text(String text, int x, int y, int argb);

    /** Limits drawing to a rectangle until {@link #unclip}; never nested. */
    void clip(int left, int top, int right, int bottom);

    void unclip();
}
