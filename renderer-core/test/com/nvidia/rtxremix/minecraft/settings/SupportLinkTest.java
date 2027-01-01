/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SupportLinkTest {
    @Test
    void theButtonOnlyEverOpensPatreon() {
        assertTrue(SupportLink.PATREON.isEmpty()
                || SupportLink.PATREON.matches("https://(www\\.)?patreon\\.com/[A-Za-z0-9_/-]+"), SupportLink.PATREON);
    }
}
