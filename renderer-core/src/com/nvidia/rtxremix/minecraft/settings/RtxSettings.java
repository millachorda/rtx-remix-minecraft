/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Id-indexed registry of curated settings; the list/map structure is immutable after construction.
 * {@link #resetAll()} resets each overridden setting through its applier and mutates live renderer state.
 * Iteration order = insertion order.
 */
public final class RtxSettings {

    private final List<RtxSetting<?>> all;
    private final Map<String, RtxSetting<?>> byId;
    private PerformanceProfiles performanceProfiles;

    public RtxSettings(List<RtxSetting<?>> settings) {
        Map<String, RtxSetting<?>> map = new LinkedHashMap<>();
        for (RtxSetting<?> s : settings) {
            if (map.put(s.id(), s) != null) {
                throw new IllegalArgumentException("Duplicate setting id: " + s.id());
            }
        }
        this.all = Collections.unmodifiableList(new ArrayList<>(settings));
        this.byId = Collections.unmodifiableMap(map);
    }

    public List<RtxSetting<?>> all() {
        return all;
    }

    public List<RtxSetting<?>> group(SettingGroup group) {
        List<RtxSetting<?>> out = new ArrayList<>();
        for (RtxSetting<?> s : all) {
            if (s.group() == group) {
                out.add(s);
            }
        }
        return out;
    }

    List<RtxSetting<?>> category(SettingCategory category) {
        List<RtxSetting<?>> out = new ArrayList<>();
        for (RtxSetting<?> setting : all) {
            if (setting.group().category() == category) {
                out.add(setting);
            }
        }
        return out;
    }

    public RtxSetting<?> byId(String id) {
        return byId.get(id);
    }

    /** The performance profile controller bound to this registry, or null when there is none. */
    public PerformanceProfiles performanceProfiles() {
        return performanceProfiles;
    }

    /** Binds the profile controller whose setting is in this registry. */
    public void attach(PerformanceProfiles profiles) {
        this.performanceProfiles = profiles;
        profiles.bind(this);
    }

    /**
     * Resets every setting. The profile setting resets last, so the bundle of its default
     * (Auto) is what the bundled settings end on rather than their individual defaults.
     */
    public void resetAll() {
        resetWhere(null);
    }

    void resetGroup(SettingGroup group) {
        resetWhere(group);
    }

    private void resetWhere(SettingGroup group) {
        RtxSetting<?> profile = null;
        for (RtxSetting<?> setting : all) {
            if (group != null && setting.group() != group) {
                continue;
            }
            if (PerformanceProfile.SETTING_ID.equals(setting.id())) {
                profile = setting;
            } else {
                setting.reset();
            }
        }
        if (profile != null) {
            profile.reset();
        }
    }

    boolean hasOverrides(SettingGroup group) {
        for (RtxSetting<?> setting : all) {
            if (setting.group() == group && !setting.isDefault()) {
                return true;
            }
        }
        return false;
    }
}
