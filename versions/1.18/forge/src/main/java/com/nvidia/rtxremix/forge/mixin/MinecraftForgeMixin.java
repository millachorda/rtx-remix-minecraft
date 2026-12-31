/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.forge.ForgeClientBootstrap;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reports the client's shutdown while its world and GL context still exist. */
@Mixin(Minecraft.class)
abstract class MinecraftForgeMixin {
    @Inject(method = "destroy", at = @At("HEAD"))
    private void rtxremix$onClientStopping(CallbackInfo ci) {
        ForgeClientBootstrap.onClientStopping();
    }
}
