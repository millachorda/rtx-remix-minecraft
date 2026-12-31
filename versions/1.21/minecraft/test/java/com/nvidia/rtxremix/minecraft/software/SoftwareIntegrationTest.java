/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.nvidia.rtxremix.minecraft.MixinContractAssertions;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The software renderer's hooks, texts and choice against this Minecraft version. */
class SoftwareIntegrationTest {
    private static final String CONFIG = "rtx-remix-renderer.software.mixins.json";

    @Test
    void hooksResolve() throws Exception {
        MixinContractAssertions.assertRequiredSelectorsResolve(getClass(), "Software", CONFIG);
    }

    @Test
    void aBrokenHookCannotStopTheGame() throws IOException {
        JsonObject config = json(CONFIG);
        assertFalse(config.get("required").getAsBoolean());
        assertEquals(0, config.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
        assertEquals(SoftwareMixinPlugin.class.getName(), config.get("plugin").getAsString());
    }

    @Test
    void everyOutcomeHasItsTexts() throws IOException {
        for (String language : new String[] {"en_us", "es_es"}) {
            JsonObject texts = json("assets/rtx-remix-renderer/lang/" + language + ".json");
            for (SoftwareMode.Outcome outcome : SoftwareMode.Outcome.values()) {
                assertTrue(texts.has(outcome.key()), language + " " + outcome.key());
            }
            assertTrue(texts.has("rtxremix.software.title") && texts.has("rtxremix.software.message"));
        }
    }

    @Test
    void matrixInverseUndoesTheMatrix() {
        float[] m = {1.2f, .1f, 0, .3f, 0, 2, .5f, 0, -.4f, 0, -1.1f, -1, 3, 0, -.1f, .2f};
        float[] inverse = new float[16];
        assertTrue(SoftwareRenderer.invert(m, inverse));
        for (int c = 0; c < 4; c++) {
            for (int r = 0; r < 4; r++) {
                float sum = 0;
                for (int k = 0; k < 4; k++) {
                    sum += m[k * 4 + r] * inverse[c * 4 + k];
                }
                assertEquals(r == c ? 1 : 0, sum, 1e-4);
            }
        }
        assertFalse(SoftwareRenderer.invert(new float[16], inverse));
    }

    @Test
    void theContextDecidesLast() {
        assertNull(SoftwareMode.refusal(false, "NVIDIA GeForce GTX 1060 6GB/PCIe/SSE2"));
        assertNull(SoftwareMode.refusal(false, "Apple M1"));
        assertEquals(SoftwareMode.Outcome.UNAVAILABLE, SoftwareMode.refusal(false, "Apple M4"));
        assertEquals(SoftwareMode.Outcome.UNAVAILABLE, SoftwareMode.refusal(false, "NVIDIA GeForce RTX 2060/PCIe/SSE2"));
        assertEquals(SoftwareMode.Outcome.UNAVAILABLE, SoftwareMode.refusal(false, null));
        assertNull(SoftwareMode.refusal(true, "NVIDIA GeForce RTX 5070/PCIe/SSE2"));
    }

    @Test
    void theChoiceStartsOffAndIsRemembered(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("config/rtxremix-software.properties");
        assertFalse(SoftwareMode.readEnabled(file));
        SoftwareMode.writeEnabled(file, true);
        assertTrue(SoftwareMode.readEnabled(file));
        SoftwareMode.writeEnabled(file, false);
        assertFalse(SoftwareMode.readEnabled(file));
        Files.writeString(file, "enabled=\\uZZ");
        assertFalse(SoftwareMode.readEnabled(file));
    }

    private static JsonObject json(String resource) throws IOException {
        try (var stream = SoftwareIntegrationTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
