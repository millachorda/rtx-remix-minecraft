/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.nvidia.rtxremix.minecraft.terrain.ChunkManager;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owns the selected {@link PerformanceProfile} and keeps it honest.
 *
 * <p>Selecting a profile applies its bundle once, each value through its setting's own
 * applier, skipping settings this session does not offer and values already live. Changing a
 * bundled setting afterwards to anything but the selected tier's value makes the profile
 * {@link PerformanceProfile#CUSTOM}. While the settings file loads, that tracking is
 * suspended, and once it is read the selected profile is applied again; so a saved Auto
 * profile follows a new GPU, and a stale saved value never turns a profile into Custom.
 */
public final class PerformanceProfiles {

    private static final Logger LOGGER = LoggerFactory.getLogger(PerformanceProfiles.class);

    private final Supplier<PerformanceProfile> autoResolver;
    private final BooleanSupplier otherHorizon;
    private PerformanceProfile selected = PerformanceProfile.AUTO;
    private PerformanceProfile loggedAuto;
    private RtxSettings settings;
    private boolean applying;
    private boolean suspended;

    /** @param autoResolver the tier {@link PerformanceProfile#AUTO} stands for on this machine */
    public PerformanceProfiles(Supplier<PerformanceProfile> autoResolver) {
        this(autoResolver, ChunkManager::otherModDrawsHorizon);
    }

    PerformanceProfiles(Supplier<PerformanceProfile> autoResolver, BooleanSupplier otherHorizon) {
        this.autoResolver = Objects.requireNonNull(autoResolver, "autoResolver");
        this.otherHorizon = Objects.requireNonNull(otherHorizon, "otherHorizon");
    }

    /** A tier's bundle here: no extended horizon beside a mod that draws its own. */
    private Map<String, Object> bundleOf(PerformanceProfile tier) {
        Map<String, Object> bundle = tier.bundle();
        if (!bundle.containsKey(PerformanceProfile.EXTENDED_HORIZON_ID) || !otherHorizon.getAsBoolean()) {
            return bundle;
        }
        Map<String, Object> adjusted = new LinkedHashMap<>(bundle);
        adjusted.put(PerformanceProfile.EXTENDED_HORIZON_ID, 0);
        return adjusted;
    }

    /** The persisted, menu-facing setting; Auto by default. */
    public RtxSetting<Integer> setting() {
        return RtxSetting.ofInt(PerformanceProfile.SETTING_ID, SettingGroup.PERFORMANCE_PROFILE,
                "rtxremix.setting.performance.profile", "rtxremix.setting.performance.profile.tip",
                0, PerformanceProfile.values().length - 1, PerformanceProfile.AUTO.ordinal(),
                () -> selected.ordinal(),
                value -> select(PerformanceProfile.fromOrdinal(value)));
    }

    /** Starts tracking the bundled settings of the registry the {@link #setting()} lives in. */
    public void bind(RtxSettings registry) {
        this.settings = registry;
        for (String id : PerformanceProfile.bundledIds()) {
            RtxSetting<?> setting = registry.byId(id);
            if (setting != null) {
                setting.addApplyListener(() -> onBundledSettingApplied(id));
            }
        }
    }

    public PerformanceProfile selected() {
        return selected;
    }

    /** The tier whose bundle is in force: the selected one, Auto resolved, or Custom. */
    public PerformanceProfile effective() {
        return selected != PerformanceProfile.AUTO ? selected : autoTier();
    }

    /** The tier Auto stands for on this machine, whatever is selected. */
    public PerformanceProfile autoTier() {
        PerformanceProfile resolved = autoResolver.get();
        return resolved != null && resolved.concrete() ? resolved : PerformanceProfile.MEDIUM;
    }

    /** Selects a profile and, unless it is Custom, applies its bundle once. */
    public void select(PerformanceProfile profile) {
        selected = Objects.requireNonNull(profile, "profile");
        if (profile != PerformanceProfile.CUSTOM) {
            applyBundle();
        }
    }

    /** Stops Custom tracking while saved values are read back. */
    public void beginLoad() {
        suspended = true;
    }

    /** Resumes tracking and re-applies the selected profile over what was read. */
    public void endLoad() {
        suspended = false;
        if (selected != PerformanceProfile.CUSTOM) {
            applyBundle();
        }
    }

    private void applyBundle() {
        PerformanceProfile tier = effective();
        if (selected == PerformanceProfile.AUTO && tier != loggedAuto) {
            loggedAuto = tier;
            LOGGER.info("Performance profile Auto chose {} for this GPU", tier.id());
        }
        if (settings == null) {
            return;
        }
        applying = true;
        try {
            for (Map.Entry<String, Object> entry : bundleOf(tier).entrySet()) {
                RtxSetting<?> setting = settings.byId(entry.getKey());
                if (setting != null) {
                    applyIfDifferent(setting, entry.getValue());
                }
            }
        } finally {
            applying = false;
        }
        LOGGER.info("Performance profile {} applied ({})", selected.id(), tier.id());
    }

    @SuppressWarnings("unchecked")
    private static <T> void applyIfDifferent(RtxSetting<T> setting, Object value) {
        T typed = (T) value;
        if (!Objects.equals(setting.get(), typed)) {
            setting.apply(typed);
        }
    }

    private void onBundledSettingApplied(String id) {
        if (applying || suspended || selected == PerformanceProfile.CUSTOM || settings == null) {
            return;
        }
        Object expected = bundleOf(effective()).get(id);
        if (expected == null) {
            return;
        }
        if (!Objects.equals(settings.byId(id).get(), expected)) {
            selected = PerformanceProfile.CUSTOM;
        }
    }
}
