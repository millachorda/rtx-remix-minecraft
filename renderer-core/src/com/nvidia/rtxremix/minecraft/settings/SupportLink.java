/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.settings;

/** Where players who want to can support the project. */
public final class SupportLink {
    /** The project's Patreon page; the title screen shows no button while it is empty. */
    public static final String PATREON = address("https://www.patreon.com/millachorda");

    private SupportLink() {
    }

    /** Keeps the compiler from copying the address into every version's classes. */
    private static String address(String value) {
        return value;
    }
}
