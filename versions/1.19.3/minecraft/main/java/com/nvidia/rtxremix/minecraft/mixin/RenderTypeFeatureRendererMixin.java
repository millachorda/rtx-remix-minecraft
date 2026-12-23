/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.nvidia.rtxremix.minecraft.entity.FeatureGroupCapture;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets a capture run a feature renderer's {@code buildGroup} into its own consumers;
 * see {@link FeatureGroupCapture}. Outside a capture {@code getVertexBuilder} is
 * vanilla's.
 */
@Mixin(RenderTypeFeatureRenderer.class)
public abstract class RenderTypeFeatureRendererMixin<S extends SubmitNode> implements FeatureGroupCapture {

    /** The capture's consumers while {@link #rtxremix$captureGroup} runs, else null. */
    @Unique private @Nullable Function<RenderType, VertexConsumer> rtxremix$sink;

    @Shadow
    protected abstract void buildGroup(FeatureFrameContext context, List<S> submits);

    @Inject(method = "getVertexBuilder", at = @At("HEAD"), cancellable = true)
    private void rtxremix$captureVertexBuilder(RenderType renderType,
                                               CallbackInfoReturnable<VertexConsumer> cir) {
        Function<RenderType, VertexConsumer> sink = rtxremix$sink;
        if (sink != null) {
            cir.setReturnValue(sink.apply(renderType));
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void rtxremix$captureGroup(FeatureFrameContext context, List<SubmitNode> submits,
                                      Function<RenderType, VertexConsumer> sink) {
        Function<RenderType, VertexConsumer> previous = rtxremix$sink;
        rtxremix$sink = sink;
        try {
            buildGroup(context, (List<S>) (List<?>) submits);
        } finally {
            rtxremix$sink = previous;
        }
    }
}
