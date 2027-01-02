/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the one draw of a GUI icon, so that only icons use the RTX icon pipeline. */
@Mixin(GuiItemAtlas.class)
public abstract class GuiItemAtlasMixin {
    @Inject(method = "drawToSlot", at = @At("HEAD"))
    private void rtxremix$beginIcon(
            int slotX, int slotY, boolean clear, ItemStackRenderState item, CallbackInfo ci) {
        BlockIcons.beginIcon(item.usesBlockLight());
    }

    @Inject(method = "drawToSlot", at = @At("RETURN"))
    private void rtxremix$endIcon(
            int slotX, int slotY, boolean clear, ItemStackRenderState item, CallbackInfo ci) {
        BlockIcons.endIcon();
    }
}
