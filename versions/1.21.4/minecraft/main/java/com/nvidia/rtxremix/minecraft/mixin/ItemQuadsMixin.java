/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import java.util.List;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Draws the quads of a block icon with the RTX icon shader; see {@link BlockIcons}. */
@Mixin(ItemRenderer.class)
public abstract class ItemQuadsMixin {
    @Inject(method = "renderItem", at = @At("HEAD"))
    private static void rtxremix$beginIcon(
            ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light,
            int overlay, int[] tints, BakedModel model, RenderType type, ItemStackRenderState.FoilType foil, CallbackInfo ci) {
        if (context == ItemDisplayContext.GUI) {
            BlockIcons.beginIcon(model.usesBlockLight());
        }
    }

    @Inject(method = "renderItem", at = @At("RETURN"))
    private static void rtxremix$endIcon(
            ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light,
            int overlay, int[] tints, BakedModel model, RenderType type, ItemStackRenderState.FoilType foil, CallbackInfo ci) {
        if (context == ItemDisplayContext.GUI) {
            BlockIcons.endIcon();
        }
    }

    @Inject(method = "getFoilBuffer", at = @At("HEAD"))
    private static void rtxremix$beginQuads(
            MultiBufferSource buffers, RenderType type, boolean sheeted, boolean foil,
            CallbackInfoReturnable<VertexConsumer> cir) {
        BlockIcons.beginQuads(buffers, type, foil);
    }

    @Inject(method = "renderQuadList", at = @At("HEAD"), cancellable = true)
    private static void rtxremix$drawIconQuads(
            PoseStack pose, VertexConsumer vertices, List<BakedQuad> quads, int[] tints, int light, int overlay,
            CallbackInfo ci) {
        if (BlockIcons.drawQuads(pose, quads, quad -> rtxremix$tint(tints, quad), light)) {
            ci.cancel();
        }
    }

    @Unique
    private static int rtxremix$tint(int[] tints, BakedQuad quad) {
        int index = quad.getTintIndex();
        return index >= 0 && index < tints.length ? tints[index] : -1;
    }
}
