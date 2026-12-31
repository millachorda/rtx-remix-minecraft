/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(LevelExtractor.class)
abstract class GlobalBlockEntityNeoForgeMixin {
    /**
     * NeoForge tests every block entity's render bounds against the frustum,
     * the global ones included, which vanilla draws wherever the camera looks.
     * The second call in {@code extractVisibleBlockEntities} is the global
     * loop, and a null frustum skips the test there.
     */
    @ModifyArg(
            method = "extractVisibleBlockEntities(Lnet/minecraft/client/Camera;F"
                    + "Lnet/minecraft/client/renderer/state/level/LevelRenderState;"
                    + "Lnet/minecraft/client/renderer/culling/Frustum;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;ZLnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;",
                    ordinal = 1),
            index = 4)
    private Frustum rtxremix$drawGlobalBlockEntitiesOffScreen(Frustum frustum) {
        return MinecraftRuntime.shouldDrawOffScreenBlockEntities() ? null : frustum;
    }
}
