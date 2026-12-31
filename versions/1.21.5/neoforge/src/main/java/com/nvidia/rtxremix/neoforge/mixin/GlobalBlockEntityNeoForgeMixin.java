/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LevelRenderer.class)
abstract class GlobalBlockEntityNeoForgeMixin {
    /**
     * NeoForge tests every block entity's render bounds against the frustum,
     * the global ones included, which vanilla draws wherever the camera looks.
     * The second call in {@code renderBlockEntities} is the global loop.
     */
    @WrapOperation(
            method = "renderBlockEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/ClientHooks;isBlockEntityRendererVisible(Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/client/renderer/culling/Frustum;)Z",
                    ordinal = 1),
            remap = false)
    private boolean rtxremix$drawGlobalBlockEntitiesOffScreen(
            BlockEntityRenderDispatcher dispatcher,
            BlockEntity blockEntity,
            Frustum frustum,
            Operation<Boolean> original) {
        return MinecraftRuntime.shouldDrawOffScreenBlockEntities()
                || original.call(dispatcher, blockEntity, frustum);
    }
}
