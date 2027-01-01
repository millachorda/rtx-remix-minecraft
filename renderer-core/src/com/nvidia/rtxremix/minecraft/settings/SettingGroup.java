/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

/** Ordering of constants drives ordering of rows in the settings screen. */
public enum SettingGroup {
    PERFORMANCE_PROFILE(SettingCategory.PERFORMANCE, "rtxremix.settings.group.performanceProfile"),
    UPSCALING(SettingCategory.PERFORMANCE, "rtxremix.settings.group.upscaling"),
    RENDER_DISTANCE(SettingCategory.PERFORMANCE, "rtxremix.settings.group.renderDistance"),
    TERRAIN_DETAIL(SettingCategory.PERFORMANCE, "rtxremix.settings.group.terrainDetail"),
    FRAMERATE(SettingCategory.PERFORMANCE, "rtxremix.settings.group.framerate"),
    MEMORY(SettingCategory.PERFORMANCE, "rtxremix.settings.group.memory"),
    SUNLIGHT(SettingCategory.LIGHTING, "rtxremix.settings.group.sunlight"),
    SKY(SettingCategory.SKY, "rtxremix.settings.group.sky"),
    CLOUDS(SettingCategory.SKY, "rtxremix.settings.group.clouds"),
    BLOCK_LIGHTS(SettingCategory.BLOCK_LIGHTS, "rtxremix.settings.group.blockLights"),
    HELD_LIGHTS(SettingCategory.LIGHTING, "rtxremix.settings.group.heldLights"),
    TONEMAPPING(SettingCategory.IMAGE, "rtxremix.settings.group.tonemapping"),
    EYE_ADAPTATION(SettingCategory.IMAGE, "rtxremix.settings.group.eyeAdaptation"),
    MATERIALS(SettingCategory.MATERIALS, "rtxremix.settings.group.materials"),
    SOUND(SettingCategory.SOUND, "rtxremix.settings.group.sound");

    private final SettingCategory category;
    private final String labelKey;

    SettingGroup(SettingCategory category, String labelKey) {
        this.category = category;
        this.labelKey = labelKey;
    }

    SettingCategory category() {
        return category;
    }

    String labelKey() {
        return labelKey;
    }
}
