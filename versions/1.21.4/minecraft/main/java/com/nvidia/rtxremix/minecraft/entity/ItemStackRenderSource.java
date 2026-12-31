/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The item stack an {@code ItemStackRenderState} was last resolved from, and the living
 * entity holding it, carried on the state by {@code ItemRendererMixin}.
 *
 * <p>Vanilla resolves an item's model into a render state when it extracts the frame
 * and renders the state later, by which time the stack is out of scope. The capture
 * still asks the stack what terrain layer its block belongs to and whether it carries a
 * lit element, and asks its holder whether that element is burning, so
 * {@code HeldItemRendererMixin} records both on the state as it is resolved.
 */
public interface ItemStackRenderSource {

    /**
     * Records the stack the state is being resolved from, and its holder when a living
     * entity holds it; null for an item no living entity holds, such as one on a shelf
     * or in an item display.
     */
    void rtxremix$setItemSource(ItemStack stack, @Nullable LivingEntity holder);
}
