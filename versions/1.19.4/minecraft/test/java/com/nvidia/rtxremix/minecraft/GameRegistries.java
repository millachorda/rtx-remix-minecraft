/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import java.lang.reflect.Field;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;

/**
 * Lets a unit test load this version's registry classes, which refuse to outside a started
 * game. The whole bootstrap is no option: Forge's part of it needs a running mod loader.
 */
public final class GameRegistries {
    private GameRegistries() {
    }

    public static void allow() throws ReflectiveOperationException {
        SharedConstants.tryDetectVersion();
        Field started = Bootstrap.class.getDeclaredField("isBootstrapped");
        started.setAccessible(true);
        started.setBoolean(null, true);
        // First, as the game does: the registry keys need it loaded.
        BuiltInRegistries.REGISTRY.keySet();
    }
}
