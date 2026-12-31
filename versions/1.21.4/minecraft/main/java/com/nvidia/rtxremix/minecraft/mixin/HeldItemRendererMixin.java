/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.entity.ItemStackRenderSource;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Records on every resolved item render state the stack it came from and who holds it.
 *
 * <p>First-person items and every entity's hands alike are resolved here, while the stack
 * and its holder are still in scope. {@link ItemRendererMixin} reads both when the state is
 * rendered inside a capture, to classify the stack and decide whether a held torch burns.
 */
@Mixin(ItemModelResolver.class)
public class HeldItemRendererMixin {
    // At RETURN because the resolve clears the state first.
    @Inject(method = "updateForTopItem", at = @At("RETURN"))
    private void rtxremix$recordItemSource(
            ItemStackRenderState output, ItemStack stack, ItemDisplayContext displayContext,
            boolean leftHanded, @Nullable Level level, @Nullable LivingEntity holder, int seed,
            CallbackInfo ci) {
        ((ItemStackRenderSource) output).rtxremix$setItemSource(stack, holder);
    }
}
