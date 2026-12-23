/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.entity.ItemStackRenderSource;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells the capture who is holding the item being rendered.
 *
 * <p>Every item render state, first person and every entity's hands alike, is resolved
 * through {@code updateForTopItem}, while the stack and its owner are still in scope.
 * The stack, and the owner when it is a living entity, are recorded on the state here,
 * so when the state is submitted inside a capture the item renderer's hook can classify
 * the stack and decide whether a held torch is burning. Which first-person hand an item
 * is in is the first-person pass's to record, since it submits each hand separately.
 */
@Mixin(ItemModelResolver.class)
public class HeldItemRendererMixin {

    @Inject(
        method = "updateForTopItem(Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/ItemOwner;I)V",
        at = @At("RETURN")
    )
    private void rtxremix$recordItemSource(ItemStackRenderState output, ItemStack item,
                                           ItemDisplayContext displayContext, @Nullable Level level,
                                           @Nullable ItemOwner owner, int seed, CallbackInfo ci) {
        // At RETURN because the resolve clears the state first.
        ((ItemStackRenderSource) output).rtxremix$setItemSource(
                item, owner instanceof LivingEntity holder ? holder : null);
    }
}
