/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks the draw of a GUI icon, so that only icons use the RTX icon shader. */
@Mixin(ItemStackRenderState.class)
public abstract class ItemIconStateMixin {
    @Shadow
    ItemDisplayContext displayContext;

    @Shadow
    public abstract boolean usesBlockLight();

    @Inject(method = "render", at = @At("HEAD"))
    private void rtxremix$beginIcon(
            PoseStack pose, MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        if (displayContext == ItemDisplayContext.GUI) {
            BlockIcons.beginIcon(usesBlockLight());
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void rtxremix$endIcon(
            PoseStack pose, MultiBufferSource buffers, int light, int overlay, CallbackInfo ci) {
        if (displayContext == ItemDisplayContext.GUI) {
            BlockIcons.endIcon();
        }
    }
}
