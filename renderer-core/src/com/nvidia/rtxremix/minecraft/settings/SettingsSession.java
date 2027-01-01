/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The edits of one visit to the settings screen. Every change is live at once, or as soon as the
 * control settles for the expensive ones; {@link #apply} keeps the changes and {@link #undo} goes
 * back to the values from when the screen opened or from the last apply.
 */
final class SettingsSession {

    /** How long a control rests, when no mouse release says so, before an expensive change runs. */
    private static final long SETTLE_NANOS = 350_000_000L;

    private final RtxSettings settings;
    private final SettingsHost host;
    private final Map<String, Object> baseline = new LinkedHashMap<>();
    private final Map<String, Object> pending = new LinkedHashMap<>();
    private boolean rebuildTerrain;
    private boolean rebuildBlockLights;
    private long lastEdit;

    SettingsSession(RtxSettings settings, SettingsHost host) {
        this.settings = settings;
        this.host = host;
        capture();
    }

    /** The value a control shows: the one waiting to settle, or the live one. */
    Object value(RtxSetting<?> setting) {
        Object waiting = pending.get(setting.id());
        return waiting != null ? waiting : setting.get();
    }

    void set(RtxSetting<?> setting, Object value, long now) {
        if (same(value(setting), value)) {
            return;
        }
        lastEdit = now;
        if (PerformanceProfile.SETTING_ID.equals(setting.id())) {
            // Settle first, so no waiting value lands over the new bundle.
            settle();
            write(setting, value);
        } else if (!setting.applySliderValueImmediately() || setting.group() == SettingGroup.BLOCK_LIGHTS) {
            pending.put(setting.id(), value);
        } else {
            write(setting, value);
        }
    }

    /** Runs what waits for a control to come to rest. */
    void tick(long now, boolean dragging) {
        if (!dragging && now - lastEdit > SETTLE_NANOS) {
            settle();
        }
    }

    void settle() {
        Map<String, Object> waiting = new LinkedHashMap<>(pending);
        pending.clear();
        waiting.forEach((id, value) -> write(settings.byId(id), value));
        if (rebuildTerrain) {
            boolean blockLights = rebuildBlockLights;
            rebuildTerrain = false;
            rebuildBlockLights = false;
            host.rebuildTerrain(blockLights);
        }
    }

    boolean isChanged() {
        for (RtxSetting<?> setting : settings.all()) {
            if (isChanged(setting)) {
                return true;
            }
        }
        return false;
    }

    boolean isChanged(RtxSetting<?> setting) {
        return !same(baseline.get(setting.id()), value(setting));
    }

    void apply() {
        settle();
        capture();
        host.save();
    }

    void undo() {
        pending.clear();
        // The profile first: it writes its bundle, over which any other value is then restored.
        RtxSetting<?> profile = settings.byId(PerformanceProfile.SETTING_ID);
        if (profile != null) {
            write(profile, baseline.get(profile.id()));
        }
        for (RtxSetting<?> setting : settings.all()) {
            if (setting != profile) {
                write(setting, baseline.get(setting.id()));
            }
        }
        settle();
    }

    /** Previews the defaults of some settings; the profile last, so its bundle is what they end on. */
    void reset(List<RtxSetting<?>> some) {
        RtxSetting<?> profile = null;
        for (RtxSetting<?> setting : some) {
            pending.remove(setting.id());
            if (PerformanceProfile.SETTING_ID.equals(setting.id())) {
                profile = setting;
            } else {
                write(setting, setting.defaultValue());
            }
        }
        if (profile != null) {
            write(profile, profile.defaultValue());
        }
        settle();
    }

    private void capture() {
        for (RtxSetting<?> setting : settings.all()) {
            baseline.put(setting.id(), setting.get());
        }
    }

    @SuppressWarnings("unchecked")
    private void write(RtxSetting<?> setting, Object value) {
        // Unchanged values are left alone: some setters override a gameplay profile when written.
        if (same(setting.get(), value)) {
            return;
        }
        ((RtxSetting<Object>) setting).apply(value);
        if (setting.group() == SettingGroup.BLOCK_LIGHTS || setting.group() == SettingGroup.MATERIALS) {
            rebuildTerrain = true;
            rebuildBlockLights |= setting.group() == SettingGroup.BLOCK_LIGHTS;
        }
    }

    /** Decimal settings feed float renderer values, so they compare at that precision. */
    private static boolean same(Object a, Object b) {
        return a instanceof Double && b instanceof Double
                ? Float.compare(((Double) a).floatValue(), ((Double) b).floatValue()) == 0 : a.equals(b);
    }
}
