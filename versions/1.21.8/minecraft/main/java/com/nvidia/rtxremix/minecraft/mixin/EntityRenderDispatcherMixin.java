/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.entity.EntityRenderContext;
import com.nvidia.rtxremix.minecraft.entity.RemixVertexConsumerProvider;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Brackets each entity render with a capture boundary on the thread-local
 * {@link EntityRenderContext}.
 *
 * <p>Every {@code EntityRenderDispatcher.render()} ends in the private overload that takes
 * the render state and its renderer. It opens the boundary at HEAD with the
 * remix-pass flag and closes it at RETURN. Nesting is the context's concern: an
 * entity rendered from inside another render appends to the enclosing capture
 * instead of starting its own.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    @Inject(
        method = "render(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/EntityRenderer;)V",
        at = @At("HEAD")
    )
    private <S extends EntityRenderState> void rtxremix$onRenderStart(
            S state, double x, double y, double z,
            PoseStack matrices, MultiBufferSource vertexConsumers,
            int light, EntityRenderer<?, S> renderer, CallbackInfo ci) {
        EntityRenderContext.get().begin(RemixVertexConsumerProvider.of(vertexConsumers) != null);
    }

    @Inject(
        method = "render(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;ILnet/minecraft/client/renderer/entity/EntityRenderer;)V",
        at = @At("RETURN")
    )
    private <S extends EntityRenderState> void rtxremix$onRenderEnd(
            S state, double x, double y, double z,
            PoseStack matrices, MultiBufferSource vertexConsumers,
            int light, EntityRenderer<?, S> renderer, CallbackInfo ci) {
        EntityRenderContext.get().end();
    }
}
