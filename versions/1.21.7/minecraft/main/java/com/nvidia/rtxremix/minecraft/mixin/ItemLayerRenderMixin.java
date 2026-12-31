/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.entity.RemixVertexConsumerProvider;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws a hand-held item's lit element while its block-space pose is still on the stack; see {@code ItemRendererMixin}. */
@Mixin(ItemStackRenderState.LayerRenderState.class)
public class ItemLayerRenderMixin {
    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;popPose()V")
    )
    private void rtxremix$renderHeldFlame(PoseStack poseStack, MultiBufferSource buffers,
                                          int lightCoords, int overlayCoords, CallbackInfo ci) {
        RemixVertexConsumerProvider provider = RemixVertexConsumerProvider.of(buffers);
        if (provider != null) {
            provider.renderHeldItemEffect(poseStack);
        }
    }
}
