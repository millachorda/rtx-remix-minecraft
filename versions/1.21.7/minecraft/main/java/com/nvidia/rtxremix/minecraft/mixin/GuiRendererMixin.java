/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks the one draw of a GUI icon, so that only icons use the RTX icon pipeline, and draws the cached icons again
 * when RTX, the setting, or the block textures change.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Shadow
    private void invalidateItemAtlas() {
        throw new AssertionError();
    }

    @Inject(method = "renderItemToAtlas", at = @At("HEAD"))
    private void rtxremix$beginIcon(TrackingItemStackRenderState item, PoseStack pose, int x, int y, int size, CallbackInfo ci) {
        BlockIcons.beginIcon(item.usesBlockLight());
    }

    @Inject(method = "renderItemToAtlas", at = @At("RETURN"))
    private void rtxremix$endIcon(TrackingItemStackRenderState item, PoseStack pose, int x, int y, int size, CallbackInfo ci) {
        BlockIcons.endIcon();
    }

    @Inject(method = "prepareItemElements", at = @At("HEAD"))
    private void rtxremix$refreshBlockIcons(CallbackInfo ci) {
        if (BlockIcons.refresh()) {
            invalidateItemAtlas();
        }
    }
}
