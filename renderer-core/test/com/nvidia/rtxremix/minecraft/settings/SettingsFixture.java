/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.imageio.ImageIO;

/**
 * The settings screen without a game: the shipped language files, Minecraft's own default font
 * and a registry with the shipped settings on plain fields. A label in the language file that
 * this list does not know gets a wide decimal slider, so new settings are laid out here too.
 */
final class SettingsFixture implements SettingsHost {

    final Map<String, String> lang;
    final Map<String, Object> live = new HashMap<>();
    final List<String> calls = new ArrayList<>();
    final PerformanceProfiles profiles = new PerformanceProfiles(() -> PerformanceProfile.ULTRA);
    final RtxSettings settings;
    final RtxSettingsUi ui;
    long now = 1;
    boolean inWorld = true;

    SettingsFixture(String locale) {
        lang = strings("/assets/rtx-remix-renderer/lang/" + locale + ".json");
        boolean spanish = locale.startsWith("es");
        lang.put("options.on", spanish ? "Sí" : "ON");
        lang.put("options.off", spanish ? "No" : "OFF");
        lang.put("options.framerateLimit.max", spanish ? "Ilimitados" : "Unlimited");
        lang.put("options.framerate", "%s fps");

        List<RtxSetting<?>> list = new ArrayList<>();
        list.add(profiles.setting());
        choice(list, PerformanceProfile.GRAPHICS_PRESET_ID, SettingGroup.PERFORMANCE_PROFILE, 0, 3, 0);
        bool(list, "dist.autoFade", SettingGroup.RENDER_DISTANCE, true);
        number(list, "dist.light", SettingGroup.RENDER_DISTANCE, 0, 32, 0);
        number(list, "dist.entity", SettingGroup.RENDER_DISTANCE, 0, 32, 12);
        number(list, "light.reach", SettingGroup.RENDER_DISTANCE, 32, 256, 192);
        bool(list, "terrain.occlusionCull", SettingGroup.TERRAIN_DETAIL, true);
        bool(list, "terrain.farLod", SettingGroup.TERRAIN_DETAIL, true);
        number(list, "terrain.fullDetailDistance", SettingGroup.TERRAIN_DETAIL, 2, 32, 16);
        number(list, "terrain.extendedHorizon", SettingGroup.TERRAIN_DETAIL, 0, 128, 64);
        list.add(RtxSetting.ofInt("framerate.unfocused", SettingGroup.FRAMERATE,
                "rtxremix.setting.framerate.unfocused", "rtxremix.setting.framerate.unfocused.tip", 10, 260, 60,
                () -> (Integer) live.getOrDefault("framerate.unfocused", 60),
                value -> live.put("framerate.unfocused", value)).withStep(10));
        bool(list, "sky.enabled", SettingGroup.SKY, true);
        bool(list, "sky.ambient", SettingGroup.SKY, true);
        decimal(list, "sky.mieScatteringAnisotropy", "sky.haloFocus", SettingGroup.SKY, 0, 0.99, 0.9);
        decimal(list, "sky.minimumCelestialWeatherVisibility", SettingGroup.SKY, 0, 1, 0.2);
        bool(list, "clouds.procedural", SettingGroup.CLOUDS, false);
        decimal(list, "clouds.vanillaEdgeSmoothness", SettingGroup.CLOUDS, 0, 1.99, 0.5);
        decimal(list, "clouds.size", SettingGroup.CLOUDS, 0.1, 2, 1);
        decimal(list, "clouds.height", SettingGroup.CLOUDS, -128, 128, 0);
        decimal(list, "sky.sunIntensity", SettingGroup.SKY, 0, 100, 1);
        decimal(list, "sky.moonIntensity", SettingGroup.SKY, 0, 10, 1);
        decimal(list, "sky.dayAmbient", SettingGroup.SKY, 0, 5, 1);
        decimal(list, "sky.nightAmbient", SettingGroup.SKY, 0, 10, 1);
        bool(list, "heldLights.underwaterFlames", SettingGroup.HELD_LIGHTS, false);
        choice(list, PerformanceProfile.DLSS_QUALITY_ID, SettingGroup.UPSCALING, 0, 3, 3);
        bool(list, "dlss.frameGeneration", SettingGroup.UPSCALING, true);
        number(list, "dlss.generatedFrames", SettingGroup.UPSCALING, 1, 5, 2);
        choice(list, "dlss.reflex", SettingGroup.UPSCALING, 0, 2, 2);
        decimal(list, "materials.terrainEmissionMultiplier", "materials.terrainEmission",
                SettingGroup.MATERIALS, 0, 50, 1);
        bool(list, "materials.smoothReliefMaps", SettingGroup.MATERIALS, true);
        decimal(list, "post.exposure", SettingGroup.TONEMAPPING, 0, 2, 0.21405728f);
        decimal(list, "post.shadows", SettingGroup.TONEMAPPING, -5, 5, 1);
        decimal(list, "post.highlights", SettingGroup.TONEMAPPING, -5, 10, 2.6f);
        decimal(list, "post.lowLightAdaptation", SettingGroup.EYE_ADAPTATION, -5, 5, -1.7f);
        decimal(list, "post.highLightAdaptation", SettingGroup.EYE_ADAPTATION, -5, 10, 2.6f);
        named(list, "terrain.wind", SettingGroup.TERRAIN_DETAIL, 2, "off", "preset.low", "preset.high");
        number(list, "sky.sunGlare", SettingGroup.SKY, 0, 100, 50);
        named(list, "materials.textureDetail", SettingGroup.MATERIALS, 1, "off", "detail.normal", "detail.high");
        bool(list, "materials.blockIcons", SettingGroup.MATERIALS, true);
        named(list, "sound.realistic", SettingGroup.SOUND, 2, "off", "preset.low", "preset.high");
        number(list, "sound.echo", SettingGroup.SOUND, 0, 100, 50);
        addUnknown(list);

        settings = new RtxSettings(list);
        settings.attach(profiles);
        profiles.select(PerformanceProfile.AUTO);
        ui = new RtxSettingsUi(settings, this, () -> now);
        calls.clear();
    }

    private void addUnknown(List<RtxSetting<?>> list) {
        for (String key : new TreeMap<>(lang).keySet()) {
            if (!key.startsWith("rtxremix.setting.") || key.endsWith(".tip")
                    || list.stream().anyMatch(setting -> setting.labelKey().equals(key))) {
                continue;
            }
            String id = key.substring("rtxremix.setting.".length());
            boolean blockLight = id.startsWith("blockLights.");
            list.add(RtxSetting.ofFloat(id, blockLight ? SettingGroup.BLOCK_LIGHTS : SettingGroup.MATERIALS,
                    key, blockLight ? "rtxremix.setting.blockLights.multiplier.tip" : key + ".tip",
                    0.0, blockLight ? 50.0 : 100.0, 1.0,
                    () -> (Double) live.getOrDefault(id, 1.0), value -> live.put(id, value)));
        }
    }

    private void bool(List<RtxSetting<?>> list, String id, SettingGroup group, boolean normal) {
        if (lang.containsKey("rtxremix.setting." + id)) {
            list.add(RtxSetting.ofBool(id, group, "rtxremix.setting." + id, "rtxremix.setting." + id + ".tip",
                    normal, () -> (Boolean) live.getOrDefault(id, normal), value -> write(id, value)));
        }
    }

    private void number(List<RtxSetting<?>> list, String id, SettingGroup group, int min, int max, int normal) {
        if (lang.containsKey("rtxremix.setting." + id)) {
            list.add(RtxSetting.ofInt(id, group, "rtxremix.setting." + id, "rtxremix.setting." + id + ".tip",
                    min, max, normal, () -> (Integer) live.getOrDefault(id, normal), value -> write(id, value)));
        }
    }

    /** A list of named values, as the settings registered with {@link RtxSetting#withValueNames}. */
    private void named(List<RtxSetting<?>> list, String id, SettingGroup group, int normal, String... names) {
        number(list, id, group, 0, names.length - 1, normal);
        for (int i = 0; i < names.length; i++) {
            names[i] = "rtxremix.settings.value." + names[i];
        }
        list.get(list.size() - 1).withValueNames(names);
    }

    private void choice(List<RtxSetting<?>> list, String id, SettingGroup group, int min, int max, int normal) {
        number(list, id, group, min, max, normal);
        if (list.get(list.size() - 1).id().equals(id)) {
            list.get(list.size() - 1).deferSliderApply();
        }
    }

    private void decimal(List<RtxSetting<?>> list, String id, SettingGroup group,
            double min, double max, double normal) {
        decimal(list, id, id, group, min, max, normal);
    }

    private void decimal(List<RtxSetting<?>> list, String id, String label, SettingGroup group,
            double min, double max, double normal) {
        String key = "rtxremix.setting." + label;
        // Through a float, as the renderer keeps them.
        list.add(RtxSetting.ofFloat(id, group, key, key + ".tip", min, max, (double) (float) normal,
                () -> (Double) live.getOrDefault(id, (double) (float) normal),
                value -> write(id, (double) value.floatValue())));
    }

    private void write(String id, Object value) {
        live.put(id, value);
        calls.add("write " + id);
    }

    @Override
    public String text(String key, Object... args) {
        String text = lang.get(key);
        if (text == null) {
            throw new AssertionError("No translation for " + key);
        }
        return args.length == 0 ? text : String.format(text, args);
    }

    @Override
    public int width(String text) {
        return Font.WIDTHS.width(text);
    }

    @Override
    public String gpuName() {
        return "NVIDIA GeForce RTX 5090 Laptop GPU";
    }

    @Override
    public boolean reducedMotion() {
        return true;
    }

    @Override
    public void click() {
    }

    @Override
    public void save() {
        calls.add("save");
    }

    @Override
    public void rebuildTerrain(boolean blockLights) {
        calls.add("rebuild " + blockLights);
    }

    @Override
    public void openRemixMenu() {
        calls.add("menu");
    }

    @Override
    public boolean canCompare() {
        return inWorld;
    }

    @Override
    public void setRtxEnabled(boolean enabled) {
        calls.add("rtx " + enabled);
    }

    @Override
    public void close() {
        calls.add("close");
    }

    private static Map<String, String> strings(String resource) {
        Map<String, String> strings = new HashMap<>();
        for (Map.Entry<String, JsonElement> line : json(resource).entrySet()) {
            strings.put(line.getKey(), line.getValue().getAsString());
        }
        return strings;
    }

    private static JsonObject json(String resource) {
        try (InputStream in = open(resource)) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static InputStream open(String resource) {
        InputStream in = SettingsFixture.class.getResourceAsStream(resource);
        if (in == null) {
            throw new AssertionError(resource + " is not on the test classpath");
        }
        return in;
    }

    /**
     * Minecraft's default font, measured the way the game does: the rightmost opaque column of a
     * glyph cell plus one pixel, scaled by the provider's height; the first provider with a code
     * point wins. A character that needs the Unifont fallback fails instead of measuring short.
     */
    static final class Font {

        static final Font WIDTHS = new Font();

        record Glyph(BufferedImage image, int x, int y, int width, int height, float scale, int ascent) {}

        final Map<Integer, Integer> advances = new HashMap<>();
        final Map<Integer, Glyph> glyphs = new HashMap<>();

        private Font() {
            advances.put((int) ' ', 4);
            String split = "/assets/minecraft/font/include/default.json";
            String file = SettingsFixture.class.getResource(split) == null
                    ? "/assets/minecraft/font/default.json" : split;
            for (JsonElement element : json(file).getAsJsonArray("providers")) {
                JsonObject provider = element.getAsJsonObject();
                if ("bitmap".equals(provider.get("type").getAsString())) {
                    load(provider);
                }
            }
        }

        int width(String text) {
            return text.codePoints().map(codePoint -> {
                Integer advance = advances.get(codePoint);
                if (advance == null) {
                    throw new AssertionError(String.format(
                            "U+%04X in \"%s\" is not in the default font", codePoint, text));
                }
                return advance;
            }).sum();
        }

        private void load(JsonObject provider) {
            String file = provider.get("file").getAsString();
            BufferedImage image;
            try (InputStream in = open("/assets/minecraft/textures/" + file.substring(file.indexOf(':') + 1))) {
                image = ImageIO.read(in);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            JsonArray rows = provider.getAsJsonArray("chars");
            int columns = (int) rows.get(0).getAsString().codePoints().count();
            int cellWidth = image.getWidth() / columns;
            int cellHeight = image.getHeight() / rows.size();
            float scale = (provider.has("height") ? provider.get("height").getAsInt() : 8) / (float) cellHeight;
            for (int row = 0; row < rows.size(); row++) {
                int[] codePoints = rows.get(row).getAsString().codePoints().toArray();
                for (int column = 0; column < codePoints.length; column++) {
                    int codePoint = codePoints[column];
                    if (codePoint == 0 || advances.containsKey(codePoint)) {
                        continue;
                    }
                    int width = inkWidth(image, column * cellWidth, row * cellHeight, cellWidth, cellHeight);
                    advances.put(codePoint, (int) (0.5 + width * scale) + 1);
                    glyphs.put(codePoint, new Glyph(image, column * cellWidth, row * cellHeight,
                            cellWidth, cellHeight, scale, provider.get("ascent").getAsInt()));
                }
            }
        }

        private static int inkWidth(BufferedImage image, int left, int top, int width, int height) {
            for (int x = width - 1; x >= 0; x--) {
                for (int y = 0; y < height; y++) {
                    if (image.getRGB(left + x, top + y) >>> 24 != 0) {
                        return x + 1;
                    }
                }
            }
            return 0;
        }
    }
}
