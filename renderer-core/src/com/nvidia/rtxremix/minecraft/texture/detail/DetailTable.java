/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Which surface class each texture gets, from {@code assets/rtx-remix-renderer/texture_detail.json}.
 *
 * <p>Rules are tried in order against the texture's path without {@code textures/} and {@code .png}, for example
 * {@code entity/cow/cow}, and the first match wins. {@code *} matches any run of characters, including slashes.
 */
public final class DetailTable {
    private static final String RESOURCE = "/assets/rtx-remix-renderer/texture_detail.json";
    /** Class name for a texture that must stay as it is. */
    private static final String NONE = "none";

    /** A rule of the table with its class names resolved. */
    public static final class Rule {
        final String name;
        final Pattern pattern;
        /** Null when matching textures are left alone. */
        final DetailMaterial material;
        /** Whether this rule only catches textures the table does not know. */
        final boolean fallback;
        final int[] size;
        final int[][] parts;
        final DetailMaterial[] partMaterials;
        final int[] colors;
        final DetailMaterial[] colorMaterials;
        final DetailMaterial eye;

        private Rule(JsonRule json, String match, Map<String, DetailMaterial> materials) {
            name = json.use;
            pattern = Pattern.compile(("\\Q" + match + "\\E").replace("*", "\\E.*\\Q"));
            material = material(materials, json.use);
            fallback = json.fallback;
            size = json.size;
            int partCount = json.parts == null ? 0 : json.parts.size();
            parts = new int[partCount][4];
            partMaterials = new DetailMaterial[partCount];
            for (int i = 0; i < partCount; i++) {
                List<Object> part = json.parts.get(i);
                for (int j = 0; j < 4; j++) {
                    parts[i][j] = ((Number) part.get(j)).intValue();
                }
                partMaterials[i] = material(materials, (String) part.get(4));
            }
            int colorCount = json.colors == null ? 0 : json.colors.size();
            colors = new int[colorCount];
            colorMaterials = new DetailMaterial[colorCount];
            int next = 0;
            if (json.colors != null) {
                for (Map.Entry<String, String> entry : json.colors.entrySet()) {
                    colors[next] = Integer.parseInt(entry.getKey().substring(1), 16);
                    colorMaterials[next++] = material(materials, entry.getValue());
                }
            }
            eye = material(materials, "eye");
        }

        private static DetailMaterial material(Map<String, DetailMaterial> materials, String name) {
            if (NONE.equals(name)) {
                return null;
            }
            DetailMaterial material = materials.get(name);
            if (material == null) {
                throw new IllegalArgumentException("Unknown surface class " + name);
            }
            return material;
        }

        public String className() { return name; }
        public boolean isFallback() { return fallback; }
        public boolean isNone() { return material == null; }
    }

    private static final class Json {
        Map<String, DetailMaterial> materials;
        List<JsonRule> rules;
    }

    private static final class JsonRule {
        List<String> match;
        String use;
        boolean fallback;
        int[] size;
        List<List<Object>> parts;
        Map<String, String> colors;
    }

    private final List<Rule> rules = new ArrayList<>();
    /** Hash of the table's text, so a cached texture is dropped when the table changes. */
    final int fingerprint;

    private DetailTable(String text) {
        Json json = new Gson().fromJson(text, Json.class);
        for (JsonRule rule : json.rules) {
            for (String match : rule.match) {
                rules.add(new Rule(rule, match, json.materials));
            }
        }
        fingerprint = text.hashCode();
    }

    public static DetailTable parse(Reader reader) throws IOException {
        StringBuilder text = new StringBuilder();
        char[] buffer = new char[8192];
        for (int read = reader.read(buffer); read >= 0; read = reader.read(buffer)) {
            text.append(buffer, 0, read);
        }
        return new DetailTable(text.toString());
    }

    public static DetailTable load() throws IOException {
        try (InputStream in = DetailTable.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("Missing " + RESOURCE);
            }
            return parse(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
    }

    /** The first rule matching a texture path, or null when nothing matches. */
    public Rule rule(String path) {
        for (Rule rule : rules) {
            if (rule.pattern.matcher(path).matches()) {
                return rule;
            }
        }
        return null;
    }
}
