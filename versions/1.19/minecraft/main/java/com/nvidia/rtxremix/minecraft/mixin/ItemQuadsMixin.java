/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import java.util.List;
import net.minecraft.client.color.item.ItemColors;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Draws the quads of a block icon with the RTX icon shader; see {@link BlockIcons}. */
@Mixin(ItemRenderer.class)
public abstract class ItemQuadsMixin {
    @Shadow
    @Final
    private ItemColors itemColors;

    @Inject(method = "render", at = @At("HEAD"))
    private void rtxremix$beginIcon(
            ItemStack stack, ItemTransforms.TransformType context, boolean leftHanded, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay, BakedModel model, CallbackInfo ci) {
        if (context == ItemTransforms.TransformType.GUI) {
            BlockIcons.beginIcon(model.usesBlockLight());
        }
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void rtxremix$endIcon(
            ItemStack stack, ItemTransforms.TransformType context, boolean leftHanded, PoseStack pose,
            MultiBufferSource buffers, int light, int overlay, BakedModel model, CallbackInfo ci) {
        if (context == ItemTransforms.TransformType.GUI) {
            BlockIcons.endIcon();
        }
    }

    @Inject(method = {"getFoilBuffer", "getFoilBufferDirect"}, at = @At("HEAD"))
    private static void rtxremix$beginQuads(
            MultiBufferSource buffers, RenderType type, boolean sheeted, boolean foil,
            CallbackInfoReturnable<VertexConsumer> cir) {
        BlockIcons.beginQuads(buffers, type, foil);
    }

    @Inject(method = "renderQuadList", at = @At("HEAD"), cancellable = true)
    private void rtxremix$drawIconQuads(
            PoseStack pose, VertexConsumer vertices, List<BakedQuad> quads, ItemStack stack, int light, int overlay,
            CallbackInfo ci) {
        if (BlockIcons.drawQuads(pose, quads, quad -> itemColors.getColor(stack, quad.getTintIndex()), light)) {
            ci.cancel();
        }
    }
}
