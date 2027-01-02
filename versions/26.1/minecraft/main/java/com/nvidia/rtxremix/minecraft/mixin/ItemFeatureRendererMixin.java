/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.nvidia.rtxremix.minecraft.texture.BlockIcons;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Sends the quads of a block icon to the RTX icon pipeline; see {@link BlockIcons}. */
@Mixin(ItemFeatureRenderer.class)
public abstract class ItemFeatureRendererMixin {
    @Shadow
    @Final
    private QuadInstance quadInstance;

    @ModifyExpressionValue(
            method = "renderItem",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/resources/model/geometry/BakedQuad;materialInfo()Lnet/minecraft/client/resources/model/geometry/BakedQuad$MaterialInfo;"))
    private BakedQuad.MaterialInfo rtxremix$useIconPipeline(
            BakedQuad.MaterialInfo material, MultiBufferSource.BufferSource buffers, OutlineBufferSource outlines,
            SubmitNodeStorage.ItemSubmit submit) {
        // An enchanted icon keeps Minecraft's pipeline, which draws the glint.
        int tile = submit.foilType() == ItemStackRenderState.FoilType.NONE ? BlockIcons.tileCoords(material) : -1;
        quadInstance.setOverlayCoords(tile < 0 ? submit.overlayCoords() : tile);
        return tile < 0 ? material : new BakedQuad.MaterialInfo(
                material.sprite(), material.layer(), BlockIcons.renderType(material), material.tintIndex(),
                material.shade(), material.lightEmission());
    }
}
