/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

/** The pages of the RTX settings screen, in order. One without settings is left out. */
enum SettingCategory {
    PERFORMANCE("rtxremix.settings.category.performance"),
    LIGHTING("rtxremix.settings.category.lighting"),
    SKY("rtxremix.settings.category.sky"),
    IMAGE("rtxremix.settings.category.image"),
    MATERIALS("rtxremix.settings.category.materials"),
    BLOCK_LIGHTS("rtxremix.settings.category.blockLights"),
    SOUND("rtxremix.settings.category.sound"),
    /** Also holds the button for NVIDIA's own menu, so it shows even without settings. */
    ADVANCED("rtxremix.settings.category.advanced");

    private final String labelKey;

    SettingCategory(String labelKey) {
        this.labelKey = labelKey;
    }

    String labelKey() {
        return labelKey;
    }
}
