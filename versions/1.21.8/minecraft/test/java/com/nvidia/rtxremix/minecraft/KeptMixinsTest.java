/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class KeptMixinsTest {
    private static final String PACKAGE = "com/nvidia/rtxremix/minecraft/mixin/";

    /** A mixin that stays without Remix and uses one that does not stops Minecraft from loading its resources. */
    @Test
    void aMixinKeptWithoutRemixUsesOnlyMixinsThatAreKeptToo() throws IOException {
        Pattern used = Pattern.compile(Pattern.quote(PACKAGE) + "(\\w+)");
        for (String kept : RemixMixinPlugin.KEPT_WHEN_DISABLED) {
            try (InputStream in = RemixMixinPlugin.class.getClassLoader()
                    .getResourceAsStream(PACKAGE + kept + ".class")) {
                if (in == null) continue; // another loader's, or not in this version
                Matcher names = used.matcher(new String(in.readAllBytes(), StandardCharsets.ISO_8859_1));
                while (names.find()) {
                    assertTrue(RemixMixinPlugin.KEPT_WHEN_DISABLED.contains(names.group(1)),
                            kept + " uses " + names.group(1) + ", which is left out without Remix");
                }
            }
        }
    }
}
