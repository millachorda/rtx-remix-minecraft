/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.entity.EntityRenderContext;
import com.nvidia.rtxremix.minecraft.entity.HeldItemEffectsRenderer;
import com.nvidia.rtxremix.minecraft.entity.ItemStackRenderSource;
import com.nvidia.rtxremix.minecraft.terrain.capture.BlockQuadEmitter;
import com.nvidia.rtxremix.minecraft.texture.BlockTextureManager;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records the terrain layer of the block item being rendered, tells the capture who
 * holds it and whether its lit element is out, and adds the lit element of a hand-held
 * item.
 *
 * <p>Minecraft routes ordinary opaque items through its translucent item layer,
 * and clear glass through its cutout one, so the render layer alone cannot tell
 * a pane of stained glass from an apple, or clear glass from a torch. The
 * {@code ItemStack} can; {@link HeldItemRendererMixin} records it on the render state
 * when the state is resolved, and the state's render is the last point at which it is in
 * scope before the geometry reaches capture.
 */
@Mixin(ItemStackRenderState.class)
public abstract class ItemRendererMixin implements ItemStackRenderSource {

    @Shadow
    ItemDisplayContext displayContext;

    @Shadow
    boolean isLeftHand;

    @Shadow
    public abstract boolean isEmpty();

    @Shadow
    public abstract ItemTransform transform();

    private @Nullable ItemStack rtxremix$stack;
    private @Nullable LivingEntity rtxremix$holder;

    @Override
    public void rtxremix$setItemSource(ItemStack stack, @Nullable LivingEntity holder) {
        rtxremix$stack = stack;
        rtxremix$holder = holder;
    }

    /** Releases the stack and holder with the rest of the state, so a cleared state keeps no entity reachable. */
    @Inject(method = "clear", at = @At("HEAD"))
    private void rtxremix$clearItemSource(CallbackInfo ci) {
        rtxremix$stack = null;
        rtxremix$holder = null;
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void rtxremix$beginItem(
            PoseStack matrices, MultiBufferSource vertexConsumers, int light, int overlay, CallbackInfo ci) {
        EntityRenderContext context = EntityRenderContext.get();
        if (context.isRemixPass() && rtxremix$stack != null) {
            context.setBlockItemLayer(rtxremix$blockLayer(rtxremix$stack));
            context.setHeldItemHolder(rtxremix$holder);
            context.setHeldItemDoused(HeldItemEffectsRenderer.isDoused(rtxremix$stack));
        }
    }

    /**
     * Adds the item's lit element right after its own quads, in the item's block-space pose,
     * which each layer has popped by now. Running here rather than in a hand-specific
     * renderer covers every hand-held render with one hook.
     */
    @Inject(method = "render", at = @At("RETURN"))
    private void rtxremix$endItem(
            PoseStack matrices, MultiBufferSource vertexConsumers, int light, int overlay, CallbackInfo ci) {
        EntityRenderContext context = EntityRenderContext.get();
        if (!context.isRemixPass() || rtxremix$stack == null) {
            return;
        }
        if (!isEmpty()) {
            ItemTransform transform = transform();
            matrices.pushPose();
            transform.apply(isLeftHand, matrices);
            matrices.translate(-0.5F, -0.5F, -0.5F);
            HeldItemEffectsRenderer.render(
                    rtxremix$stack, displayContext, matrices, vertexConsumers, transform.scale.x());
            matrices.popPose();
        }
        context.setBlockItemLayer(EntityRenderContext.NO_BLOCK_ITEM);
        context.setHeldItemDoused(false);
        context.clearHeldItemHolder();
    }

    /**
     * Asks the question terrain asks of a placed block, through the same
     * classifier, so a held block is classified exactly as its placed
     * counterpart is.
     */
    private static int rtxremix$blockLayer(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem
                ? BlockTextureManager.layerType(
                        BlockQuadEmitter.classifyBlockLayer(blockItem.getBlock().defaultBlockState()))
                : EntityRenderContext.NO_BLOCK_ITEM;
    }
}
