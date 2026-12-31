/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import com.nvidia.rtxremix.minecraft.settings.RtxSetting;
import com.nvidia.rtxremix.minecraft.settings.RtxSettingsStore;
import com.nvidia.rtxremix.minecraft.settings.SettingGroup;
import java.nio.file.Path;
import java.util.List;

/** The two sound settings. Static, because sound also runs when Remix, and its menu, do not. */
public final class SoundSettings {
    public static final String LEVEL_ID = "sound.realistic";
    public static final String ECHO_ID = "sound.echo";
    public static final int OFF = 0;
    public static final int LOW = 1;
    public static final int HIGH = 2;
    static final int DEFAULT_ECHO = 50;

    private static final String[] LEVEL_NAMES = {
        "rtxremix.settings.value.off",
        "rtxremix.settings.value.preset.low",
        "rtxremix.settings.value.preset.high",
    };

    private static volatile int level = HIGH;
    private static volatile int echo = DEFAULT_ECHO;

    private SoundSettings() {
    }

    public static int level() {
        return level;
    }

    public static void setLevel(int value) {
        level = Math.max(OFF, Math.min(HIGH, value));
    }

    /** Echo strength in percent. */
    public static int echo() {
        return echo;
    }

    public static void setEcho(int value) {
        echo = Math.max(0, Math.min(100, value));
    }

    /** Rows for the settings registry. */
    public static List<RtxSetting<?>> settings() {
        return List.of(
                RtxSetting.ofInt(LEVEL_ID, SettingGroup.SOUND, "rtxremix.setting.sound.realistic",
                        "rtxremix.setting.sound.realistic.tip", OFF, HIGH, HIGH,
                        SoundSettings::level, SoundSettings::setLevel),
                RtxSetting.ofInt(ECHO_ID, SettingGroup.SOUND, "rtxremix.setting.sound.echo",
                        "rtxremix.setting.sound.echo.tip", 0, 100, DEFAULT_ECHO,
                        SoundSettings::echo, SoundSettings::setEcho));
    }

    /** Translation key of a level's name, or null when the setting shows a plain number. */
    public static String valueKey(String settingId, int value) {
        return LEVEL_ID.equals(settingId) && value >= OFF && value <= HIGH ? LEVEL_NAMES[value] : null;
    }

    /** Reads the saved values directly; the registry never loads on a machine without Remix. */
    public static void loadSaved(Path file) {
        RtxSettingsStore.peekInt(file, LEVEL_ID).ifPresent(SoundSettings::setLevel);
        RtxSettingsStore.peekInt(file, ECHO_ID).ifPresent(SoundSettings::setEcho);
    }
}
