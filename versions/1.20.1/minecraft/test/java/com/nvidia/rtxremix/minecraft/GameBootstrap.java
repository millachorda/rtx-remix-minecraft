/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft;

import java.util.Arrays;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** Fills Minecraft's registries for tests that read them. */
public final class GameBootstrap {
    private GameBootstrap() {
    }

    public static void run() {
        SharedConstants.tryDetectVersion();
        try {
            Bootstrap.bootStrap();
        } catch (ExceptionInInitializerError e) {
            // Forge loads its network events as the last step, with every registry already
            // filled. Those classes need the launcher's transformer, which tests do not have.
            if (Arrays.stream(e.getStackTrace()).noneMatch(frame ->
                    frame.getClassName().equals("net.minecraftforge.network.NetworkHooks"))) {
                throw e;
            }
        }
    }
}
