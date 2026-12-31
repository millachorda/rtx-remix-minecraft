/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.Locale;

/** How much changing a setting can move the framerate, as the settings screen states it. */
public enum PerformanceImpact {
    NONE,
    LOW,
    MEDIUM,
    HIGH,
    VARIES;

    String labelKey() {
        return "rtxremix.settings.impact." + name().toLowerCase(Locale.ROOT);
    }
}
