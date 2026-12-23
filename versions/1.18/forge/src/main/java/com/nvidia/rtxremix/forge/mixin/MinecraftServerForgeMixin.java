/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Mixin for Minecraft server integration. */
@Mixin(MinecraftServer.class)
public class MinecraftServerForgeMixin {

    @Inject(method = "reload", at = @At("HEAD"))
    private void onServerReload(CallbackInfo ci) {
        // Hook for server reload
    }
}
