/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.forge.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.settings.RtxSettings;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LayoutSettings;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

 /** Adapts Forge screen initialization for RTX Remix settings. */
@Mixin(Screen.class)
abstract class RtxSettingsScreenMixin {
    @Shadow @Final
    private Component title;

    @Shadow
    protected Screen parent;

    @Shadow
    protected Minecraft minecraft;

    @Shadow
    @Final
    private LinearLayout layout;

    @Inject(
            method = "init",
            at = @At("RETURN"))
    private void rtxremix$onScreenInit(CallbackInfo ci) {
        RtxSettings settings = RtxSettings.getOrDefault();
        BlockTextureManager textures = BlockTextureManager.get();
        if (textures != null) {
            textures.commitTerrainEmissionMultiplier();
        }
    }

    @Inject(
            method = "repositionElements",
            at = @At("RETURN"))
    private void rtxremix$onReposition(CallbackInfo ci) {
        MinecraftRuntime.rebuildLoadedTerrain();
    }
}
