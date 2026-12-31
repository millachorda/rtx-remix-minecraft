/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Captures block entities where vanilla extracts them, instead of rendering them twice.
 *
 * <p>Vanilla extracts a render state for each block entity it will draw and submits the
 * states to the frame's feature renderers later. Each state vanilla extracts is offered
 * to {@code RemixRenderer.renderBlockEntityInPlace}, which submits it through the same
 * renderer to the Remix capture stack and collector and hands the result to the
 * submitter; the state is then withheld from vanilla's frame, so the raster draw never
 * happens. Vanilla's camera-relative matrix stack is not involved: the capture supplies
 * an identity one so the geometry stays block-local. When Remix declines, vanilla keeps
 * the state and renders it as usual.
 *
 * <p>The frustum, render-distance and renderer checks all run inside that
 * extraction, so only a block entity vanilla would draw reaches capture. A block entity
 * a renderer submits from inside an entity capture, as an item's special model does,
 * arrives through that capture's collector and becomes that owner's parts.
 */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {

    // Vanilla's signature, and the wider one of a loader that passes the frustum along.
    @ModifyReturnValue(
        method = {
            "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;",
            "tryExtractRenderState(Lnet/minecraft/world/level/block/entity/BlockEntity;FLnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;Lnet/minecraft/client/renderer/culling/Frustum;)Lnet/minecraft/client/renderer/blockentity/state/BlockEntityRenderState;"
        },
        at = @At("RETURN")
    )
    private @Nullable BlockEntityRenderState rtxremix$captureBlockEntityInPlace(
            @Nullable BlockEntityRenderState state, @Local(argsOnly = true) BlockEntity be) {
        if (state == null) {
            return null;
        }
        RemixRenderer renderer = MinecraftRuntime.renderer();
        BlockEntityRenderDispatcher dispatcher = (BlockEntityRenderDispatcher) (Object) this;
        CameraRenderState camera = Minecraft.getInstance().gameRenderer.getGameRenderState()
                .levelRenderState.cameraRenderState;
        boolean captured = renderer != null
                && be.hasLevel()
                && renderer.renderBlockEntityInPlace(be,
                        (captureMatrices, captureCollector) ->
                                dispatcher.submit(state, captureMatrices, captureCollector, camera));
        return captured ? null : state;
    }
}
