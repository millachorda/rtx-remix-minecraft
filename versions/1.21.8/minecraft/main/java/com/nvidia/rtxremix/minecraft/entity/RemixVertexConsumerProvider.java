/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import com.nvidia.rtxremix.minecraft.texture.ScrolledGlintTextures;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * The {@link MultiBufferSource} every Remix capture pass renders into.
 *
 * <p>Stands in for the vanilla {@code MultiBufferSource.BufferSource} while an
 * entity, the first-person model or a block entity is rendered for Remix. For each
 * {@link RenderType} requested via {@link #getBuffer(RenderType)}, it returns a
 * part-recording {@link RemixCapturingConsumer} that records vertices alongside the
 * layer's texture {@link ResourceLocation}.
 *
 * <h3>Usage per capture</h3>
 * <ol>
 *   <li>Call {@link #beginEntity()} before rendering</li>
 *   <li>Pass this provider to the vanilla renderer</li>
 *   <li>Call {@link #endEntity()} after rendering; it returns all captured layers</li>
 * </ol>
 *
 * <h3>Enchantment glint</h3>
 * Vanilla draws the glint as a second pass over the surface it covers, with the
 * time-scrolled glint texturing, wherever the surface passed its alpha test. Here it
 * becomes an emissive overlay over the same geometry, drawn with the per-frame scrolled
 * glint texture of {@link ScrolledGlintTextures}. {@code ItemFoilMixin} requests a surface
 * and the glint owed to it together, the surface is captured as before and
 * {@link #endEntity} appends its overlay; a glint layer a mod requests by itself is
 * rewritten into one in place.
 */
public class RemixVertexConsumerProvider implements MultiBufferSource {

    /**
     * Consumers created during the current entity's render, keyed by RenderLayer, in
     * request order. Multiple layers per entity are common (body + eyes + glint) but the
     * count is small, so parallel arrays with a linear scan replace a map: a map entry per
     * layer per entity was a steady allocation on the render thread.
     */
    private RenderType[] activeLayers = new RenderType[8];
    private RemixCapturingConsumer[] activeConsumers = new RemixCapturingConsumer[8];
    /** The glint each active layer was requested with, or null. */
    private RenderLayerUtils.GlintLayer[] activeGlints = new RenderLayerUtils.GlintLayer[8];
    private int activeCount;

    /** Pool of consumers for reuse. Only safe when consumers are consumed before next beginEntity(). */
    private final List<RemixCapturingConsumer> consumerPool = new ArrayList<>();

    /** Reusable result buffer, only safe when caller consumes before next beginEntity(). */
    private final List<CapturedLayer> resultBuffer = new ArrayList<>();

    /** Glint overlays appended by {@link #endEntity}; returned to the pool by beginEntity(). */
    private final List<RemixCapturingConsumer> glintOverlays = new ArrayList<>();

    /** The block the captured geometry is local to; see {@link #setBlockOrigin}. */
    private int originX, originY, originZ;

    // ---- Per-capture lifecycle ----

    /**
     * Begins capturing for a new entity. Clears previous capture state.
     */
    public void beginEntity() {
        for (int i = 0; i < activeCount; i++) {
            RemixCapturingConsumer consumer = activeConsumers[i];
            consumer.clear();
            consumerPool.add(consumer);
            activeConsumers[i] = null;
            activeLayers[i] = null;
            activeGlints[i] = null;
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

    /**
     * Sets the block whose local space the current capture is in, after
     * {@link #beginEntity}. Only surfaces whose texture coordinates are projected from
     * position read it, so neighbouring end portal blocks continue one texture; a
     * capture that never sets it projects as if at the origin.
     */
    public void setBlockOrigin(BlockPos pos) {
        originX = pos.getX();
        originY = pos.getY();
        originZ = pos.getZ();
    }

    /**
     * Ends capturing for the current entity and returns all captured layers.
     * The returned list is reused; callers must consume it before the next
     * {@link #beginEntity()} call.
     */
    public List<CapturedLayer> endEntity() {
        resultBuffer.clear();
        int nextGlintIndex = 0;
        boolean anyGlint = false;
        for (int i = 0; i < activeCount; i++) {
            RemixCapturingConsumer consumer = activeConsumers[i];
            consumer.finishOpenVertex();
            // A cuboid part carries no vertices, so a layer can be non-empty with zero
            // captured vertices. layerIndex is assigned at first request, so dropping
            // an empty layer here cannot shift the others.
            if (consumer.getVertexCount() > 0 || consumer.getPartCount() > 0) {
                RenderType renderLayer = activeLayers[i];
                RenderLayerUtils.GlintLayer glint = activeGlints[i];
                if (glint != null && glint.overlayOnly()) {
                    // Idempotent: a replayed layer's cuboids already carry glint mappings.
                    consumer.writeGlintOverlay(consumer, glint,
                            masksGlint(renderLayer), skipsGlintCards(renderLayer));
                }
                anyGlint |= glint != null && !glint.overlayOnly();
                CapturedLayer layer = consumer.capturedLayer();
                layer.bind(renderLayer, glint);
                resultBuffer.add(layer);
                nextGlintIndex = Math.max(nextGlintIndex, consumer.getLayerIndex() + 1);
            }
        }
        if (anyGlint) {
            appendGlintOverlays(nextGlintIndex);
        }
        // The active set is kept: beginEntity() returns it to the pool.
        return resultBuffer;
    }

    /**
     * Appends the glint overlay of every surface layer that draws one, after every
     * surface layer, so the overlay's shell sits above whatever it covers. Its layer
     * index counts on from the highest captured one rather than from the request count,
     * so a replayed pose, which never requests layers that captured nothing, keys the
     * same overlay meshes as the capture it replays.
     */
    private void appendGlintOverlays(int firstIndex) {
        int surfaceLayers = resultBuffer.size();
        int index = firstIndex;
        for (int i = 0; i < surfaceLayers; i++) {
            CapturedLayer surface = resultBuffer.get(i);
            RenderLayerUtils.GlintLayer glint = surface.requestedGlint();
            if (glint == null || glint.overlayOnly()) continue;
            RemixCapturingConsumer source = surface.consumer();
            RenderType renderLayer = surface.renderLayer();
            RemixCapturingConsumer overlay = acquireConsumer(
                    glintTexture(renderLayer, source.getTextureId(), glint), source.getTopology(), source.isTransientGeometry());
            glintOverlays.add(overlay);
            overlay.writeGlintOverlay(source, glint, masksGlint(renderLayer), skipsGlintCards(renderLayer));
            if (overlay.getPartCount() == 0) continue;
            overlay.setLayerIndex(index++);
            CapturedLayer layer = overlay.capturedLayer();
            layer.bind(renderLayer, glint);
            resultBuffer.add(layer);
        }
    }

    // Vanilla adds the glint only where the surface survives its alpha test. An opaque
    // surface has no holes. On an atlas the holes are item cards, whose rebuilt faces
    // cover only opaque texels; a part that kept a whole face is left without glint. Any
    // other surface with holes (chainmail, armor) samples the glint through a texture
    // masked by its own coverage, in its own UVs. A glint pass whose surface is unknown is
    // requested by its own layer, and is drawn whole.

    private static boolean masksGlint(RenderType surface) {
        return hasHoles(surface) && !samplesAtlas(surface);
    }

    private static boolean skipsGlintCards(RenderType surface) {
        return hasHoles(surface) && samplesAtlas(surface);
    }

    private static boolean hasHoles(RenderType surface) {
        return RenderLayerUtils.glint(surface) == null
                && RenderLayerUtils.surfaceMode(surface) != EntitySurfaceMode.OPAQUE;
    }

    private static boolean samplesAtlas(RenderType surface) {
        return RenderLayerUtils.capturableTexture(surface)
                .filter(texture -> texture.getPath().startsWith("textures/atlas/")).isPresent();
    }

    private static ResourceLocation glintTexture(RenderType surface, ResourceLocation surfaceTexture,
                                           RenderLayerUtils.GlintLayer glint) {
        return masksGlint(surface)
                ? ScrolledGlintTextures.maskedId(glint.glintTexture(), surfaceTexture, glint.scale())
                : ScrolledGlintTextures.scrolledId(glint.glintTexture());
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

    /** The capture provider behind {@code buffers}, or null when vanilla's own buffers are being drawn to. */
    public static @Nullable RemixVertexConsumerProvider of(MultiBufferSource buffers) {
        if (buffers instanceof RemixVertexConsumerProvider provider) return provider;
        return buffers instanceof RemixFirstPersonPass.CapturingImmediate immediate ? immediate.captureProvider : null;
    }

    // ---- Glint requests, one per ItemRenderer foil method ----

    /** {@code ItemRenderer.getFoilBuffer} of a surface that has foil. */
    public VertexConsumer getFoilBuffer(RenderType layer, boolean sheeted) {
        return getBuffer(layer, RenderLayerUtils.partGlint(sheeted));
    }

    /** {@code ItemRenderer.getArmorFoilBuffer} of a surface that has foil. */
    public VertexConsumer getArmorFoilBuffer(RenderType layer) {
        return getBuffer(layer, RenderLayerUtils.ARMOR_GLINT);
    }

    /** {@code ItemRenderer.getSpecialFoilBuffer}: the glint is projected through {@code decalPose}. */
    public VertexConsumer getSpecialFoilBuffer(RenderType layer, PoseStack.Pose decalPose) {
        VertexConsumer buffer = getBuffer(layer, RenderLayerUtils.itemGlint(ItemStackRenderState.FoilType.SPECIAL));
        if (buffer instanceof RemixCapturingConsumer capturing) capturing.setGlintDecalPose(decalPose.pose());
        return buffer;
    }

    // ---- Held item effects ----

    // The lit effect owed to the item being rendered; see setHeldItemEffect.
    private @Nullable ItemStack heldEffectStack;
    private ItemDisplayContext heldEffectContext = ItemDisplayContext.NONE;
    private float heldEffectDisplayScale;

    /**
     * Owes {@code stack}'s lit element to the item being rendered, which draws it once its
     * first layer is written and the item's block-space pose is still on the stack; see
     * {@link #renderHeldItemEffect}. Set by {@code ItemRendererMixin} for the duration of
     * one item's render.
     *
     * @param displayScale the scale of the item's display transform for its context
     */
    public void setHeldItemEffect(ItemStack stack, ItemDisplayContext context, float displayScale) {
        heldEffectStack = stack;
        heldEffectContext = context;
        heldEffectDisplayScale = displayScale;
    }

    /** Drops an owed lit element; see {@link #setHeldItemEffect}. */
    public void clearHeldItemEffect() {
        heldEffectStack = null;
    }

    /** Draws the owed lit element, once per item: a second layer of the same stack is not another item. */
    public void renderHeldItemEffect(PoseStack matrices) {
        ItemStack stack = heldEffectStack;
        if (stack == null) return;
        heldEffectStack = null;
        HeldItemEffectsRenderer.render(stack, heldEffectContext, matrices, this, heldEffectDisplayScale);
    }

    /** A consumer that discards everything written to it. */
    public static VertexConsumer discardingConsumer() {
        return NoOpVertexConsumer.INSTANCE;
    }

    // ---- Per-layer consumers ----

    /**
     * The consumer that captures {@code layer}'s vertices for the current entity, or a
     * consumer that discards them when Remix has nothing to draw for the layer.
     */
    @Override
    public VertexConsumer getBuffer(RenderType layer) {
        return getBuffer(layer, RenderLayerUtils.glint(layer));
    }

    /**
     * {@link #getBuffer(RenderType)} for a surface vanilla draws an enchantment glint over.
     *
     * @param glint the glint: for an item, whose surface is written here once and gets its
     *              overlay appended, one that is not {@code overlayOnly}; for a model, one
     *              that is, to capture the glint pass drawn over {@code layer}
     */
    VertexConsumer getBuffer(RenderType layer, @Nullable RenderLayerUtils.GlintLayer glint) {
        // Reuse consumer for same layer within one entity (e.g. left arm + right arm)
        for (int i = 0; i < activeCount; i++) {
            if (activeLayers[i].equals(layer) && Objects.equals(activeGlints[i], glint)) {
                return activeConsumers[i];
            }
        }

        Optional<ResourceLocation> texOpt = RenderLayerUtils.capturableTexture(layer);
        ResourceLocation textureId;
        if (texOpt.isPresent() && glint != null && glint.overlayOnly()) {
            // A glint pass draws the scrolled glint as an emissive overlay; see endEntity.
            textureId = glintTexture(layer, texOpt.get(), glint);
        } else if (texOpt.isPresent()) {
            textureId = texOpt.get();
        } else if (RenderLayerUtils.isCapturableUntexturedLayer(layer)) {
            // Shaded entirely by vertex colour, so it needs an identity to hang a
            // material on but no texture of its own. The lead is the only vanilla
            // layer that reaches this.
            textureId = RenderLayerUtils.UNTEXTURED_LAYER_ID;
        } else {
            // Nothing Remix can draw: shadow, debug overlays, lines, depth-only masks,
            // or text drawn over the whole scene regardless of depth.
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
            activeGlints = Arrays.copyOf(activeGlints, activeCount * 2);
        }
        activeLayers[activeCount] = layer;
        activeGlints[activeCount] = glint;
        activeConsumers[activeCount] = consumer;
        activeCount++;
        return consumer;
    }

    // ---- Result container ----

    /**
     * Captured vertex data for a single RenderLayer within an entity render: a view of the
     * consumer that captured it, holding its flat arrays directly (no copy). One instance
     * lives with each pooled consumer and is re-pointed per entity, so a frame of entity
     * capture allocates no layer objects. Valid until the provider's next
     * {@link #beginEntity()}, like the list that holds it.
     */
    public static final class CapturedLayer implements CapturedEntityLayer {
        private final RemixCapturingConsumer consumer;
        private RenderType renderLayer;
        private @Nullable RenderLayerUtils.GlintLayer requestedGlint;
        private EntityTextureKey textureKey;

        CapturedLayer(RemixCapturingConsumer consumer) {
            this.consumer = consumer;
        }

        void bind(RenderType renderLayer, @Nullable RenderLayerUtils.GlintLayer requestedGlint) {
            this.requestedGlint = requestedGlint;
            ResourceLocation id = consumer.getTextureId();
            if (this.renderLayer != renderLayer || textureKey == null || textureKey.platformKey() != id) {
                this.renderLayer = renderLayer;
                textureKey = new EntityTextureKey(
                        id.getNamespace(), id.getPath(), id);
            }
        }

        /**
         * Whether this layer is an enchantment-glint overlay. An overlay appended for a
         * surface layer shares that layer's render type; a pose snapshot skips it, since
         * replaying the surface appends it again.
         */
        public boolean isGlintOverlay() {
            return consumer.getGlintOverlay() != null;
        }

        /** Whether this overlay was appended for a surface layer rather than captured itself. */
        public boolean isAppendedGlintOverlay() {
            RenderLayerUtils.GlintLayer glint = consumer.getGlintOverlay();
            return glint != null && !glint.overlayOnly();
        }

        @Override
        public EntityTextureKey textureId() { return textureKey; }
        public RenderType renderLayer() { return renderLayer; }
        /** The glint this layer was requested with; see {@link #getBuffer(RenderType, RenderLayerUtils.GlintLayer)}. */
        @Nullable RenderLayerUtils.GlintLayer requestedGlint() { return requestedGlint; }
        public RemixCapturingConsumer consumer() { return consumer; }
        @Override
        public EntitySurfaceMode surfaceMode() {
            // The glint adds light over the surface, as vanilla's additive glint blend does.
            return consumer.getGlintOverlay() != null
                    ? EntitySurfaceMode.EMISSIVE
                    : RenderLayerUtils.surfaceMode(renderLayer);
        }
        @Override
        public CapturedEntityGeometry geometry() { return consumer; }
        public int vertexCount() { return consumer.getVertexCount(); }
        /** Order in which the entity first requested this layer; scales the shell offset. */
        public int layerIndex() { return consumer.getLayerIndex(); }
        /** How to read the vertices as triangles. */
        public EntityTopology topology() { return consumer.getTopology(); }
        /** Whether the layer's vertex content differs every frame, so a mesh built from it must not be pooled. */
        public boolean transientGeometry() { return consumer.isTransientGeometry(); }
        @Override
        public boolean isVanillaPlayerSkinLayer(Object owner) {
            return owner instanceof Player
                    && consumer.getGlintOverlay() == null
                    && renderLayer == RenderType.entityTranslucent(
                            consumer.getTextureId());
        }
    }

    // ---- No-op consumer for layers Remix cannot draw ----

    private static class NoOpVertexConsumer implements VertexConsumer {
        static final NoOpVertexConsumer INSTANCE = new NoOpVertexConsumer();
        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }
}
