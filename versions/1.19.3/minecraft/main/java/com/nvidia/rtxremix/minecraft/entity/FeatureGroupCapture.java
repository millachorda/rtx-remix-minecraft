/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.minecraft.client.renderer.rendertype.RenderType;

/**
 * Runs a vertex-writing feature renderer's group build into a capture instead of the
 * staged GPU buffer.
 *
 * <p>Implemented by {@code RenderTypeFeatureRendererMixin} on every
 * {@code RenderTypeFeatureRenderer}, which is the base vanilla's own vertex-writing
 * feature renderers and, through NeoForge's {@code RegisterFeatureRenderersEvent}, a
 * mod's renderer for its own {@code SubmitNode} type extend. Such a renderer turns a
 * node into vertices in {@code buildGroup}, asking {@code getVertexBuilder} for one
 * consumer per render type; while a capture is running, that request is answered by
 * {@code sink} instead of the staged buffer, so the node's geometry reaches the same
 * capturing consumers a vanilla feature's does.
 *
 * <p>Render thread only, like the capture it feeds.
 */
public interface FeatureGroupCapture {

    /**
     * Builds {@code submits} through the renderer's own {@code buildGroup}, with every
     * vertex consumer it asks for supplied by {@code sink}.
     */
    void rtxremix$captureGroup(
            FeatureFrameContext context,
            List<SubmitNode> submits,
            Function<RenderType, VertexConsumer> sink);
}
