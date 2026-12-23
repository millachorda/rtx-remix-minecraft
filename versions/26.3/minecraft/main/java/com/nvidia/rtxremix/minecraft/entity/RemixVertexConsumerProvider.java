/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import com.nvidia.rtxremix.minecraft.texture.ScrolledGlintTextures;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;

public class RemixVertexConsumerProvider {

    private Object[] activeLayers = new Object[8];
    private RemixCapturingConsumer[] activeConsumers = new RemixCapturingConsumer[8];
    private int activeCount;

    private final List<RemixCapturingConsumer> consumerPool = new ArrayList<>();
    private final List<CapturedLayer> resultBuffer = new ArrayList<>();
    private final List<RemixCapturingConsumer> glintOverlays = new ArrayList<>();

    private int originX, originY, originZ;

    public void beginEntity() {
        for (int i = 0; i < activeCount; i++) {
            RemixCapturingConsumer consumer = activeConsumers[i];
            consumer.clear();
            consumerPool.add(consumer);
            activeConsumers[i] = null;
            activeLayers[i] = null;
        }
        activeCount = 0;
        for (int i = 0, n = glintOverlays.size(); i < n; i++) {
            RemixCapturingConsumer consumer = glintOverlays.get(i);
            consumer.clear();
            consumerPool.add(consumer);
        }
        glintOverlays.clear();
        originX = 0;
        originY = 0;
        originZ = 0;
    }

    public void setBlockOrigin(Object pos) {
    }

    public List<CapturedLayer> endEntity() {
        resultBuffer.clear();
        int nextGlintIndex = 0;
        boolean anyGlint = false;
        for (int i = 0; i < activeCount; i++) {
            RemixCapturingConsumer consumer = activeConsumers[i];
            consumer.finishOpenVertex();
            if (consumer.getVertexCount() > 0 || consumer.getPartCount() > 0) {
                RenderLayerUtils.GlintLayer glint = RenderLayerUtils.glint(activeLayers[i]);
                if (glint != null && glint.overlayOnly()) {
                    consumer.writeGlintOverlay(consumer, glint);
                }
                anyGlint |= glint != null && !glint.overlayOnly();
                CapturedLayer layer = consumer.capturedLayer();
                layer.bind(activeLayers[i]);
                resultBuffer.add(layer);
                nextGlintIndex = Math.max(nextGlintIndex, consumer.getLayerIndex() + 1);
            }
        }
        if (anyGlint) {
            appendGlintOverlays(nextGlintIndex);
        }
        return resultBuffer;
    }

    private void appendGlintOverlays(int firstIndex) {
        int surfaceLayers = resultBuffer.size();
        int index = firstIndex;
        for (int i = 0; i < surfaceLayers; i++) {
            CapturedLayer surface = resultBuffer.get(i);
            RenderLayerUtils.GlintLayer glint = RenderLayerUtils.glint(surface.renderLayer());
            if (glint == null || glint.overlayOnly()) continue;
            RemixCapturingConsumer source = surface.consumer();
            boolean opaque = RenderLayerUtils.surfaceMode(surface.renderLayer()) == EntitySurfaceMode.OPAQUE;
            boolean masked = !opaque;
            ResourceLocation overlayTexture = masked
                    ? ScrolledGlintTextures.maskedId(glint.glintTexture(), source.getTextureId(), glint.scale())
                    : ScrolledGlintTextures.scrolledId(glint.glintTexture());
            RemixCapturingConsumer overlay = acquireConsumer(
                    overlayTexture, source.getTopology(), source.isTransientGeometry());
            glintOverlays.add(overlay);
            overlay.writeGlintOverlay(source, glint, masked, !opaque);
            if (overlay.getPartCount() == 0) continue;
            overlay.setLayerIndex(index++);
            CapturedLayer layer = overlay.capturedLayer();
            layer.bind(surface.renderLayer());
            resultBuffer.add(layer);
        }
    }

    private int markActiveCount;
    private int[] markVertexCounts = new int[8];
    private int[] markPartCounts = new int[8];

    void mark() {
        if (markVertexCounts.length < activeCount) {
            markVertexCounts = Arrays.copyOf(markVertexCounts, activeLayers.length);
            markPartCounts = Arrays.copyOf(markPartCounts, activeLayers.length);
        }
        for (int i = 0; i < activeCount; i++) {
            RemixCapturingConsumer consumer = activeConsumers[i];
            consumer.finishOpenVertex();
            markVertexCounts[i] = consumer.getVertexCount();
            markPartCounts[i] = consumer.getPartCount();
        }
        markActiveCount = activeCount;
    }

    void rollbackToMark() {
        for (int i = 0; i < activeCount; i++) {
            RemixCapturingConsumer consumer = activeConsumers[i];
            if (i < markActiveCount) {
                consumer.truncate(markVertexCounts[i], markPartCounts[i]);
            } else {
                consumer.clear();
                consumerPool.add(consumer);
                activeConsumers[i] = null;
                activeLayers[i] = null;
            }
        }
        activeCount = Math.min(activeCount, markActiveCount);
    }

    private RemixCapturingConsumer acquireConsumer(ResourceLocation textureId, EntityTopology topology,
                                                   boolean transientGeometry) {
        if (!consumerPool.isEmpty()) {
            RemixCapturingConsumer consumer = consumerPool.remove(consumerPool.size() - 1);
            consumer.reinit(textureId, true, topology, transientGeometry);
            return consumer;
        }
        return new RemixCapturingConsumer(textureId, true, topology, transientGeometry);
    }

    public static VertexConsumer discardingConsumer() {
        return NoOpVertexConsumer.INSTANCE;
    }

    public VertexConsumer getBuffer(Object layer) {
        for (int i = 0; i < activeCount; i++) {
            if (activeLayers[i].equals(layer)) {
                return activeConsumers[i];
            }
        }

        Optional<ResourceLocation> texOpt = RenderLayerUtils.capturableTexture(layer);
        ResourceLocation textureId;
        RenderLayerUtils.GlintLayer glint = texOpt.isPresent() ? RenderLayerUtils.glint(layer) : null;
        if (glint != null && glint.overlayOnly()) {
            textureId = ScrolledGlintTextures.scrolledId(glint.glintTexture());
        } else if (texOpt.isPresent()) {
            textureId = texOpt.get();
        } else if (RenderLayerUtils.isCapturableUntexturedLayer(layer)) {
            textureId = RenderLayerUtils.UNTEXTURED_LAYER_ID;
        } else {
            return NoOpVertexConsumer.INSTANCE;
        }

        EntityTopology topology = RenderLayerUtils.topology(layer)
                .orElse(EntityTopology.QUADS);
        boolean transientGeometry = RenderLayerUtils.isStreamedPerFrame(layer);
        RemixCapturingConsumer consumer = acquireConsumer(textureId, topology, transientGeometry);
        if (EndPortalSurface.isSurfaceTexture(textureId)) {
            consumer.projectTexcoords(EndPortalSurface.TILE_BLOCKS,
                    EndPortalSurface.SIDE_TILE_HEIGHT_BLOCKS, originX, originY, originZ);
        }
        consumer.setLayerIndex(activeCount);
        if (activeCount == activeLayers.length) {
            activeLayers = Arrays.copyOf(activeLayers, activeCount * 2);
            activeConsumers = Arrays.copyOf(activeConsumers, activeCount * 2);
        }
        activeLayers[activeCount] = layer;
        activeConsumers[activeCount] = consumer;
        activeCount++;
        return consumer;
    }

    public static final class CapturedLayer implements CapturedEntityLayer {
        private final RemixCapturingConsumer consumer;
        private Object renderLayer;
        private EntityTextureKey textureKey;

        CapturedLayer(RemixCapturingConsumer consumer) {
            this.consumer = consumer;
        }

        void bind(Object renderLayer) {
            ResourceLocation id = consumer.getTextureId();
            if (this.renderLayer != renderLayer || textureKey == null || textureKey.platformKey() != id) {
                this.renderLayer = renderLayer;
                textureKey = new EntityTextureKey(
                        id.getNamespace(), id.getPath(), id);
            }
        }

        public boolean isGlintOverlay() {
            return consumer.getGlintOverlay() != null;
        }

        public boolean isAppendedGlintOverlay() {
            RenderLayerUtils.GlintLayer glint = consumer.getGlintOverlay();
            return glint != null && !glint.overlayOnly();
        }

        @Override
        public EntityTextureKey textureId() { return textureKey; }
        public Object renderLayer() { return renderLayer; }
        public RemixCapturingConsumer consumer() { return consumer; }
        @Override
        public EntitySurfaceMode surfaceMode() {
            return consumer.getGlintOverlay() != null
                    ? EntitySurfaceMode.EMISSIVE
                    : RenderLayerUtils.surfaceMode(renderLayer);
        }
        @Override
        public CapturedEntityGeometry geometry() { return consumer; }
        public int vertexCount() { return consumer.getVertexCount(); }
        public int layerIndex() { return consumer.getLayerIndex(); }
        public EntityTopology topology() { return consumer.getTopology(); }
        public boolean transientGeometry() { return consumer.isTransientGeometry(); }
        @Override
        public boolean isVanillaPlayerSkinLayer(Object owner) {
            return owner instanceof Player
                    && consumer.getGlintOverlay() == null
                    && false;
        }
    }

    private static class NoOpVertexConsumer implements VertexConsumer {
        static final NoOpVertexConsumer INSTANCE = new NoOpVertexConsumer();
        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }
}