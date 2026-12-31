/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

/** What the settings screen needs from the Minecraft version it runs in. */
public interface SettingsHost {

    /** The translation of {@code key} in the game's language. */
    String text(String key, Object... args);

    /** The width of a line of text in GUI pixels. */
    int width(String text);

    /** The graphics card Remix runs on, empty when unknown. */
    String gpuName();

    /** Whether the player asked the game for less motion. */
    boolean reducedMotion();

    /** Plays the button sound. */
    void click();

    /** Writes the settings file. */
    void save();

    /** Rebuilds the terrain that a changed material or block light setting is baked into. */
    void rebuildTerrain(boolean blockLights);

    /** Opens NVIDIA's own menu. */
    void openRemixMenu();

    /** Whether RTX is on in a loaded world, so there is a picture without it to show. */
    boolean canCompare();

    void setRtxEnabled(boolean enabled);

    /** Leaves the screen. */
    void close();
}
