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
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sends the quads of a block icon to the RTX icon pipeline; see {@link BlockIcons}. */
@Mixin(ItemRenderer.class)
public abstract class ItemQuadsMixin {
    @ModifyVariable(method = "renderItem", at = @At("HEAD"), argsOnly = true)
    private static RenderType rtxremix$useIconPipeline(
            RenderType type, ItemDisplayContext context, PoseStack pose, MultiBufferSource buffers, int light,
            int overlay, int[] tints, List<BakedQuad> quads, RenderType sameType,
            ItemStackRenderState.FoilType foil) {
        // An enchanted icon keeps Minecraft's pipeline, which draws the glint.
        return foil == ItemStackRenderState.FoilType.NONE ? BlockIcons.renderType(type, quads) : type;
    }

    @Inject(method = "renderQuadList", at = @At("HEAD"), cancellable = true)
    private static void rtxremix$drawIconQuads(
            PoseStack pose, VertexConsumer vertices, List<BakedQuad> quads, int[] tints, int light, int overlay,
            CallbackInfo ci) {
        if (BlockIcons.drawQuads(pose, vertices, quads, tints, light)) {
            ci.cancel();
        }
    }
}
