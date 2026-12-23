/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.forge.ForgeQuickPlayCompatibility;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.server.MinecraftServer;

/** Ensures Forge loot modifiers are ready before the first mob death. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerForgeMixin {
    @Inject(
        method = "initServer",
        at = @At("TAIL")
    )
    private void rtxremix$ensureLootModifiersReady(CallbackInfo ci) {
        MinecraftServer server = (MinecraftServer) (Object) this;
        ForgeQuickPlayCompatibility.ensureLootModifiersReady(server);
    }
}
