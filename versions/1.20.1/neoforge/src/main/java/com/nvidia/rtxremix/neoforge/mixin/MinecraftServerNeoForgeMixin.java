/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.neoforge.NeoForgeQuickPlayCompatibility;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Applies NeoForge's missing quick-play data reload before the first server tick. */
@Mixin(MinecraftServer.class)
abstract class MinecraftServerNeoForgeMixin {
    @Inject(
            method = "runServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraftforge/server/ServerLifecycleHooks;"
                            + "handleServerStarted(Lnet/minecraft/server/MinecraftServer;)V",
                    remap = false),
            require = 0)
    private void rtxremix$initializeQuickPlayLootModifiers(CallbackInfo ci) {
        NeoForgeQuickPlayCompatibility.ensureLootModifiersReady(
                (MinecraftServer) (Object) this);
    }
}
