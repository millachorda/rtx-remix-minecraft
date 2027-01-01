/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * How each registered setting is presented: its control, its page, the text of its values and
 * where they sit on a slider. Settings registered later work without an entry here; they state
 * what differs from a plain toggle or slider on {@link RtxSetting} itself.
 */
final class RtxOptionFactory {

    enum Control { PROFILE, TOGGLE, CHOICE, SLIDER }

    static final String ENTITY_DISTANCE_ID = "dist.entity";
    static final String LIGHT_DISTANCE_ID = "dist.light";
    static final String SUN_INTENSITY_ID = "sky.sunIntensity";
    static final String PROCEDURAL_CLOUDS_ID = "clouds.procedural";
    static final String TERRAIN_EMISSION_MULTIPLIER_ID = "materials.terrainEmissionMultiplier";
    static final String TEXTURE_VRAM_ID = "memory.textureVram";
    static final String UNFOCUSED_FRAMERATE_ID = "framerate.unfocused";

    /** Value names by Remix's {@code rtx.graphicsPreset} value. */
    static final String[] GRAPHICS_PRESET_NAMES = {
        "rtxremix.settings.value.preset.ultra",
        "rtxremix.settings.value.preset.high",
        "rtxremix.settings.value.preset.medium",
        "rtxremix.settings.value.preset.low",
    };
    /** Value names by Remix's {@code rtx.qualityDLSS} value. */
    static final String[] DLSS_QUALITY_NAMES = {
        "rtxremix.settings.value.dlss.ultraPerformance",
        "rtxremix.settings.value.dlss.performance",
        "rtxremix.settings.value.dlss.balanced",
        "rtxremix.settings.value.dlss.quality",
    };

    private static final Map<String, List<String>> VALUE_NAMES = Map.of(
            PROCEDURAL_CLOUDS_ID, List.of(
                    "rtxremix.settings.value.classic", "rtxremix.settings.value.procedural"),
            PerformanceProfile.GRAPHICS_PRESET_ID, List.of(GRAPHICS_PRESET_NAMES),
            PerformanceProfile.DLSS_QUALITY_ID, List.of(DLSS_QUALITY_NAMES),
            PerformanceProfile.REFLEX_ID, List.of("rtxremix.settings.value.off",
                    "rtxremix.settings.value.reflex.on", "rtxremix.settings.value.reflex.boost"));

    /** Expected cost of the settings that predate {@link RtxSetting#withImpact}; not measured. */
    private static final Map<String, PerformanceImpact> IMPACTS = Map.ofEntries(
            Map.entry(PerformanceProfile.SETTING_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.GRAPHICS_PRESET_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.DLSS_QUALITY_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.FRAME_GENERATION_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.GENERATED_FRAMES_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.REFLEX_ID, PerformanceImpact.LOW),
            Map.entry(PerformanceProfile.FULL_DETAIL_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.FAR_LOD_ID, PerformanceImpact.HIGH),
            Map.entry(PerformanceProfile.EXTENDED_HORIZON_ID, PerformanceImpact.MEDIUM),
            Map.entry(PerformanceProfile.OCCLUSION_CULL_ID, PerformanceImpact.MEDIUM),
            Map.entry(PerformanceProfile.LIGHT_REACH_ID, PerformanceImpact.MEDIUM),
            Map.entry(PROCEDURAL_CLOUDS_ID, PerformanceImpact.MEDIUM),
            Map.entry(LIGHT_DISTANCE_ID, PerformanceImpact.MEDIUM),
            Map.entry(ENTITY_DISTANCE_ID, PerformanceImpact.MEDIUM),
            Map.entry("dist.autoFade", PerformanceImpact.NONE),
            Map.entry("sky.enabled", PerformanceImpact.LOW),
            Map.entry("sky.ambient", PerformanceImpact.LOW),
            Map.entry("sky.mieScatteringAnisotropy", PerformanceImpact.NONE),
            Map.entry("sky.minimumCelestialWeatherVisibility", PerformanceImpact.NONE),
            Map.entry(SUN_INTENSITY_ID, PerformanceImpact.NONE),
            Map.entry("sky.moonIntensity", PerformanceImpact.NONE),
            Map.entry("sky.dayAmbient", PerformanceImpact.NONE),
            Map.entry("sky.nightAmbient", PerformanceImpact.NONE),
            Map.entry("clouds.vanillaEdgeSmoothness", PerformanceImpact.NONE),
            Map.entry("clouds.size", PerformanceImpact.NONE),
            Map.entry("clouds.height", PerformanceImpact.NONE),
            Map.entry("heldLights.underwaterFlames", PerformanceImpact.NONE),
            Map.entry(TERRAIN_EMISSION_MULTIPLIER_ID, PerformanceImpact.NONE),
            Map.entry("materials.smoothReliefMaps", PerformanceImpact.LOW),
            Map.entry("post.exposure", PerformanceImpact.NONE),
            Map.entry("post.shadows", PerformanceImpact.NONE),
            Map.entry("post.highlights", PerformanceImpact.NONE),
            Map.entry("post.lowLightAdaptation", PerformanceImpact.NONE),
            Map.entry("post.highLightAdaptation", PerformanceImpact.NONE));

    /** Settings registered in the Sky group that light the world, so they show on the Light page. */
    private static final List<String> SUNLIGHT_IDS = List.of(SUN_INTENSITY_ID, "sky.moonIntensity",
            "sky.dayAmbient", "sky.nightAmbient", "sky.ambient");

    private static final double SUN_MIN_NONZERO = 0.01;
    private static final double SUN_ZERO_END = 0.02;
    private static final double MULTIPLIER_MIN_NONZERO = 0.02;
    private static final double MULTIPLIER_ZERO_END = 0.04;

    private RtxOptionFactory() {}

    static Control control(RtxSetting<?> setting) {
        if (PerformanceProfile.SETTING_ID.equals(setting.id())) {
            return Control.PROFILE;
        }
        if (!valueNames(setting).isEmpty()) {
            return Control.CHOICE;
        }
        return setting.kind() == RtxSetting.Kind.BOOL ? Control.TOGGLE : Control.SLIDER;
    }

    static SettingGroup group(RtxSetting<?> setting) {
        return SUNLIGHT_IDS.contains(setting.id()) ? SettingGroup.SUNLIGHT : setting.group();
    }

    static PerformanceImpact impact(RtxSetting<?> setting) {
        if (setting.impact() != null) {
            return setting.impact();
        }
        return IMPACTS.getOrDefault(setting.id(), setting.group() == SettingGroup.BLOCK_LIGHTS
                ? PerformanceImpact.NONE : PerformanceImpact.VARIES);
    }

    /** The translation keys of the values from {@code min} up, empty for a plain setting. */
    static List<String> valueNames(RtxSetting<?> setting) {
        return setting.valueNames().isEmpty()
                ? VALUE_NAMES.getOrDefault(setting.id(), List.of()) : setting.valueNames();
    }

    static String valueText(SettingsHost host, RtxSetting<?> setting, Object value) {
        if (control(setting) == Control.PROFILE) {
            return host.text(profileKey(PerformanceProfile.fromOrdinal((Integer) value)));
        }
        List<String> names = valueNames(setting);
        if (!names.isEmpty()) {
            return host.text(names.get(Math.max(0, Math.min(names.size() - 1, nameIndex(setting, value)))));
        }
        if (value instanceof Boolean) {
            return host.text((Boolean) value ? "options.on" : "options.off");
        }
        if (value instanceof Integer) {
            int number = (Integer) value;
            if (UNFOCUSED_FRAMERATE_ID.equals(setting.id())) {
                // Vanilla's own Max Framerate wording, so the two read alike.
                return number >= setting.max() ? host.text("options.framerateLimit.max")
                        : host.text("options.framerate", number);
            }
            if (TEXTURE_VRAM_ID.equals(setting.id())) {
                return number + "%";
            }
            return number == 0 && zeroIsAuto(setting)
                    ? host.text("rtxremix.settings.value.auto") : Integer.toString(number);
        }
        double number = (Double) value;
        String formatted = String.format(Locale.ROOT, "%.2f", number);
        if (!isMultiplier(setting)) {
            return formatted;
        }
        return number <= 0.0 ? host.text("rtxremix.settings.value.off")
                : host.text("rtxremix.settings.value.multiplier", formatted);
    }

    static String profileKey(PerformanceProfile profile) {
        return "rtxremix.settings.value.profile." + profile.id();
    }

    /** Where a value sits on its slider, 0 to 1. */
    static double progress(RtxSetting<?> setting, Object value) {
        if (value instanceof Integer) {
            int low = lowPosition(setting);
            int position = (Integer) value == 0 && zeroIsAuto(setting)
                    ? highPosition(setting) : (Integer) value / setting.step();
            return clamp((position - low) / (double) Math.max(1, highPosition(setting) - low));
        }
        double number = ((Number) value).doubleValue();
        if (isLogarithmic(setting)) {
            if (number <= 0.0) {
                return 0.0;
            }
            double least = leastNonzero(setting);
            double zeroEnd = zeroEnd(setting);
            double within = Math.log(Math.max(least, number) / least) / Math.log(setting.max() / least);
            return clamp(zeroEnd + within * (1.0 - zeroEnd));
        }
        return clamp((number - setting.min()) / (setting.max() - setting.min()));
    }

    /** The value at a slider position, the inverse of {@link #progress}. */
    static Object valueAt(RtxSetting<?> setting, double progress) {
        double at = clamp(progress);
        if (setting.kind() == RtxSetting.Kind.INT) {
            int low = lowPosition(setting);
            int position = low + (int) Math.round(at * (highPosition(setting) - low));
            return zeroIsAuto(setting) && position == highPosition(setting) ? 0 : position * setting.step();
        }
        if (isLogarithmic(setting)) {
            double zeroEnd = zeroEnd(setting);
            if (at < zeroEnd) {
                return 0.0;
            }
            double least = leastNonzero(setting);
            return least * Math.pow(setting.max() / least, (at - zeroEnd) / (1.0 - zeroEnd));
        }
        return setting.min() + at * (setting.max() - setting.min());
    }

    /**
     * The value under a dragged slider: {@link #valueAt}, except that a decimal value close to
     * the default becomes the default, which could not be hit by hand otherwise.
     */
    static Object valueAtDrag(RtxSetting<?> setting, double progress) {
        boolean nearDefault = setting.kind() == RtxSetting.Kind.FLOAT
                && Math.abs(progress - progress(setting, setting.defaultValue())) < 0.012;
        return nearDefault ? setting.defaultValue() : valueAt(setting, progress);
    }

    /** The next value in a direction, -1 or 1: a slider stops at its ends, a choice wraps. */
    static Object step(RtxSetting<?> setting, Object value, int direction) {
        switch (control(setting)) {
            case TOGGLE:
                return direction > 0;
            case PROFILE: {
                // Custom, the last ordinal, is only ever the result of a hand edit.
                int last = PerformanceProfile.ULTRA.ordinal();
                int current = (Integer) value;
                return current > last ? (direction > 0 ? 0 : last)
                        : Math.max(0, Math.min(last, current + direction));
            }
            case CHOICE: {
                int count = valueNames(setting).size();
                int towards = PerformanceProfile.GRAPHICS_PRESET_ID.equals(setting.id())
                        // Remix numbers its presets from Ultra down; the arrows run Low to Ultra.
                        ? -direction : direction;
                int index = Math.floorMod(nameIndex(setting, value) + towards, count);
                return setting.kind() == RtxSetting.Kind.BOOL ? (Object) (index == 1)
                        : (Object) ((int) setting.min() + index * setting.step());
            }
            default:
                return stepSlider(setting, value, direction);
        }
    }

    private static Object stepSlider(RtxSetting<?> setting, Object value, int direction) {
        if (value instanceof Integer) {
            int range = Math.max(1, highPosition(setting) - lowPosition(setting));
            return valueAt(setting, progress(setting, value) + direction / (double) range);
        }
        double from = (Double) value;
        double next;
        if (isLogarithmic(setting)) {
            next = (Double) valueAt(setting, progress(setting, value) + direction * 0.02);
        } else {
            double step = roundStep((setting.max() - setting.min()) / 40.0);
            double steps = from / step;
            next = step * (direction > 0 ? Math.floor(steps + 1.0e-4) + 1 : Math.ceil(steps - 1.0e-4) - 1);
            next = Math.max(setting.min(), Math.min(setting.max(), next));
        }
        double normal = (Double) setting.defaultValue();
        boolean passesDefault = direction > 0 ? from < normal && next > normal : from > normal && next < normal;
        // The two may differ by float rounding alone, and stopping there would be no step at all.
        return passesDefault && Float.compare((float) from, (float) normal) != 0 ? normal : next;
    }

    /** The smallest 1, 2 or 5 times a power of ten that is not below {@code raw}. */
    private static double roundStep(double raw) {
        double power = Math.pow(10.0, Math.floor(Math.log10(raw)));
        for (double factor : new double[] {1.0, 2.0, 5.0}) {
            if (factor * power >= raw * 0.98) {
                return factor * power;
            }
        }
        return 10.0 * power;
    }

    private static int nameIndex(RtxSetting<?> setting, Object value) {
        return value instanceof Boolean ? ((Boolean) value ? 1 : 0)
                : ((Integer) value - (int) setting.min()) / setting.step();
    }

    /**
     * Zero means Auto, Minecraft's render distance, to the two cull distances. That reads
     * backwards at the left edge of a slider, so it takes one more position on the right.
     */
    private static boolean zeroIsAuto(RtxSetting<?> setting) {
        return ENTITY_DISTANCE_ID.equals(setting.id()) || LIGHT_DISTANCE_ID.equals(setting.id());
    }

    private static int lowPosition(RtxSetting<?> setting) {
        return zeroIsAuto(setting) ? 1 : (int) setting.min() / setting.step();
    }

    private static int highPosition(RtxSetting<?> setting) {
        return (int) setting.max() / setting.step() + (zeroIsAuto(setting) ? 1 : 0);
    }

    private static boolean isMultiplier(RtxSetting<?> setting) {
        return TERRAIN_EMISSION_MULTIPLIER_ID.equals(setting.id())
                || setting.group() == SettingGroup.BLOCK_LIGHTS;
    }

    private static boolean isLogarithmic(RtxSetting<?> setting) {
        return isMultiplier(setting) || SUN_INTENSITY_ID.equals(setting.id());
    }

    private static double leastNonzero(RtxSetting<?> setting) {
        return isMultiplier(setting) ? MULTIPLIER_MIN_NONZERO : SUN_MIN_NONZERO;
    }

    private static double zeroEnd(RtxSetting<?> setting) {
        return isMultiplier(setting) ? MULTIPLIER_ZERO_END : SUN_ZERO_END;
    }

    private static double clamp(double progress) {
        return Math.max(0.0, Math.min(1.0, progress));
    }
}
