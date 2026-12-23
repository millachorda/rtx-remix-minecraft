/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge;

import com.nvidia.rtxremix.minecraft.MinecraftNetworking;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.IEventBus;

/** Forge networking registration. */
public final class ForgeNetworking {
    private ForgeNetworking() {
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addHandler(
                (payload, context) -> MinecraftNetworking.handleServerPayload(
                        context.player(), payload));
    }
}
