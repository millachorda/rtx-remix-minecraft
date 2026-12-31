/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.entity.RemixVertexConsumerProvider;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Requests an enchanted surface from a Remix capture together with the glint owed to it.
 *
 * <p>Vanilla pairs the two buffers in a consumer that writes every vertex twice, which
 * would hide the capturing consumer from the cuboid and quad hooks and leave the glint
 * unmasked where the surface has holes. The capture writes the surface once and appends
 * the glint overlay itself.
 */
@Mixin(ItemRenderer.class)
public class ItemFoilMixin {
    @Inject(method = "getFoilBuffer", at = @At("HEAD"), cancellable = true)
    private static void rtxremix$foilBuffer(MultiBufferSource buffers, RenderType layer, boolean sheeted,
                                            boolean foil, CallbackInfoReturnable<VertexConsumer> cir) {
        RemixVertexConsumerProvider provider = foil ? RemixVertexConsumerProvider.of(buffers) : null;
        if (provider != null) cir.setReturnValue(provider.getFoilBuffer(layer, sheeted));
    }

    @Inject(method = "getArmorFoilBuffer", at = @At("HEAD"), cancellable = true)
    private static void rtxremix$armorFoilBuffer(MultiBufferSource buffers, RenderType layer,
                                                 boolean foil, CallbackInfoReturnable<VertexConsumer> cir) {
        RemixVertexConsumerProvider provider = foil ? RemixVertexConsumerProvider.of(buffers) : null;
        if (provider != null) cir.setReturnValue(provider.getArmorFoilBuffer(layer));
    }

    @Inject(method = "getSpecialFoilBuffer", at = @At("HEAD"), cancellable = true)
    private static void rtxremix$specialFoilBuffer(MultiBufferSource buffers, RenderType layer,
                                                   PoseStack.Pose decalPose, CallbackInfoReturnable<VertexConsumer> cir) {
        RemixVertexConsumerProvider provider = RemixVertexConsumerProvider.of(buffers);
        if (provider != null) cir.setReturnValue(provider.getSpecialFoilBuffer(layer, decalPose));
    }
}
