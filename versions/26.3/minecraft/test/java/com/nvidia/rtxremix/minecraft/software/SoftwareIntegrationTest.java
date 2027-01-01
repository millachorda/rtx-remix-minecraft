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
import com.nvidia.rtxremix.minecraft.RemixSupport;
import com.nvidia.rtxremix.minecraft.software.SoftwareMode.Notice;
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
            for (Notice notice : Notice.values()) {
                assertTrue(notice.key() == null || texts.has(notice.key()), language + " " + notice);
            }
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
    void itStartsOnUnlessTheLastStartDied(@TempDir Path directory) throws IOException {
        SectionSource none = new SectionSource() {
            @Override
            public Object copy(int x, int y, int z) {
                return null;
            }

            @Override
            public void read(Object copy, int[] materials, byte[] light, MaterialTable table) {
            }
        };
        SoftwareMode.configure(directory, none, outcome -> { });
        assertTrue(SoftwareMode.startsOn());
        Files.writeString(directory.resolve("rtxremix-software.properties"), "enabled=false");
        SoftwareMode.configure(directory, none, outcome -> { });
        assertTrue(SoftwareMode.startsOn(), "an old remembered choice no longer counts");
        Files.writeString(directory.resolve("rtxremix-software.starting"), "");
        SoftwareMode.configure(directory, none, outcome -> { });
        assertFalse(SoftwareMode.startsOn(), "after a crash, once");
        SoftwareMode.configure(directory, none, outcome -> { });
        assertTrue(SoftwareMode.startsOn());
    }

    @Test
    void theFirstWorldSaysWhatDrawsTheGame() {
        RemixSupport.Reason mac = RemixSupport.Reason.UNSUPPORTED_PLATFORM;
        assertEquals(Notice.ON, SoftwareMode.notice(true, null, true, false, false, mac));
        assertEquals(Notice.AFTER_CRASH, SoftwareMode.notice(true, null, false, false, true, mac));
        assertEquals(Notice.NONE, SoftwareMode.notice(true, null, false, false, false, mac), "the player pressed F8");
        assertEquals(Notice.NONE, SoftwareMode.notice(true, null, true, true, false, mac), "the failure was told");
        assertEquals(Notice.NEEDS_OPENGL,
                SoftwareMode.notice(true, SoftwareMode.Outcome.NEEDS_OPENGL, true, false, false, mac));
        assertEquals(Notice.VANILLA,
                SoftwareMode.notice(true, SoftwareMode.Outcome.UNAVAILABLE, true, false, false, mac), "Mac with M3");
        assertEquals(Notice.VANILLA,
                SoftwareMode.notice(false, null, true, false, false, RemixSupport.Reason.UNSUPPORTED_GPU));
        assertEquals(Notice.REMIX_REASON,
                SoftwareMode.notice(false, null, true, false, false, RemixSupport.Reason.DRIVER_TOO_OLD));
        assertEquals(Notice.NONE,
                SoftwareMode.notice(false, null, true, false, false, RemixSupport.Reason.KILL_SWITCH));
        assertEquals(Notice.NONE, SoftwareMode.notice(false, null, true, false, false, null), "Remix runs");
    }

    private static JsonObject json(String resource) throws IOException {
        try (var stream = SoftwareIntegrationTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(stream, resource);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
