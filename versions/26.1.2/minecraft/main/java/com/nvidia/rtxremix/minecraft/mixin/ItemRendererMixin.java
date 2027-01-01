/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.entity.EntityRenderContext;
import com.nvidia.rtxremix.minecraft.entity.HeldItemEffectsRenderer;
import com.nvidia.rtxremix.minecraft.entity.ItemStackRenderSource;
import com.nvidia.rtxremix.minecraft.entity.RemixSubmitNodeCollector;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the terrain layer of the block item being submitted, tells the capture who
 * holds it and whether its lit element is out, and owes the capture the lit element of
 * a hand-held item.
 *
 * <p>Minecraft routes ordinary opaque items through its translucent item layer,
 * and clear glass through its cutout one, so the render layer alone cannot tell
 * a pane of stained glass from an apple, or clear glass from a torch. The
 * {@code ItemStack} can; {@code HeldItemRendererMixin} records it on the render state
 * when the state is resolved, and the state's submission is the last point at which
 * it is in scope before the geometry reaches capture.
 *
 * <p>The lit element is drawn by the capture's {@link RemixSubmitNodeCollector} right
 * after the item's own quads, while the matrix stack still holds the item's
 * block-space pose. Running from every item submission rather than a hand-specific
 * renderer covers every hand-held render with one hook.
 */
@Mixin(ItemStackRenderState.class)
public class ItemRendererMixin implements ItemStackRenderSource {

    @Shadow
    private int activeLayerCount;

    @Shadow
    private ItemStackRenderState.LayerRenderState[] layers;

    @Unique
    private @Nullable ItemStack rtxremix$stack;

    @Unique
    private @Nullable LivingEntity rtxremix$holder;

    @Override
    public void rtxremix$setItemSource(ItemStack stack, @Nullable LivingEntity holder) {
        rtxremix$stack = stack;
        rtxremix$holder = holder;
    }

    /** Releases the stack and holder with the rest of the state, so a cleared state keeps no entity reachable. */
    @Inject(method = "clear()V", at = @At("HEAD"))
    private void rtxremix$clearItemSource(CallbackInfo ci) {
        rtxremix$stack = null;
        rtxremix$holder = null;
    }

    @Inject(
        method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V",
        at = @At("HEAD")
    )
    private void rtxremix$beginItem(PoseStack poseStack, SubmitNodeCollector submitNodeCollector,
                                    int lightCoords, int overlayCoords, int outlineColor, CallbackInfo ci) {
        EntityRenderContext context = EntityRenderContext.get();
        if (!context.isRemixPass() || rtxremix$stack == null) {
            return;
        }
        context.setBlockItemLayer(rtxremix$blockLayer(rtxremix$stack));
        if (rtxremix$holder != null) {
            context.setHeldItemHolder(rtxremix$holder);
        }
        context.setHeldItemDoused(HeldItemEffectsRenderer.isDoused(rtxremix$stack));
        if (submitNodeCollector instanceof RemixSubmitNodeCollector collector && activeLayerCount > 0) {
            // The display transform of the item's first layer is the item model's
            // transform for this context, which scales the item down in a hand.
            collector.setHeldItemEffect(rtxremix$stack,
                    layers[0].itemTransform.scale().x());
        }
    }

    @Inject(
        method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V",
        at = @At("RETURN")
    )
    private void rtxremix$endItem(PoseStack poseStack, SubmitNodeCollector submitNodeCollector,
                                  int lightCoords, int overlayCoords, int outlineColor, CallbackInfo ci) {
        EntityRenderContext context = EntityRenderContext.get();
        if (!context.isRemixPass() || rtxremix$stack == null) {
            return;
        }
        context.setBlockItemLayer(EntityRenderContext.NO_BLOCK_ITEM);
        context.setHeldItemDoused(false);
        if (rtxremix$holder != null) {
            context.clearHeldItemHolder();
        }
        if (submitNodeCollector instanceof RemixSubmitNodeCollector collector) {
            collector.clearHeldItemEffect();
        }
    }

    /**
     * Asks the question terrain asks of a placed block, through the same
     * classifier, so a held block is classified exactly as its placed
     * counterpart is.
     */
    @Unique
    private static int rtxremix$blockLayer(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem
                ? BlockTextureManager.layerType(
                        BlockQuadEmitter.classifyBlockLayer(blockItem.getBlock().defaultBlockState()))
                : EntityRenderContext.NO_BLOCK_ITEM;
    }
}
