/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import com.mojang.blaze3d.vertex.VertexFormatElement;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import org.jetbrains.annotations.Nullable;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.resources.ResourceLocation;

/**
 * Reads the layer-level facts the capture path needs from a {@link RenderType}.
 *
 * <p>A renderer requests its {@code VertexConsumer} by layer, for example
 * {@code buffers.getBuffer(RenderType.entityCutout(textureId))},
 * so the layer is where geometry and material meet and the one place material
 * identity is read. Its composite state, reached through the access
 * transformer, gives the texture the layer is submitted under, if any. Its
 * {@link RenderPipeline} gives the shader program, blend and depth state from which
 * the {@link EntitySurfaceMode} Remix shades with and whether the geometry is
 * streamed afresh every frame are read, and its primitive topology gives the
 * {@link EntityTopology} and whether an untextured layer carries geometry worth
 * submitting at all.
 */
final class RenderLayerUtils {

    /**
     * Material identity for layers that draw without a texture. They have no
     * {@link ResourceLocation} of their own, but the submitter keys materials and mesh
     * pools by one, so they share this.
     */
    static final ResourceLocation UNTEXTURED_LAYER_ID =
            ResourceLocation.fromNamespaceAndPath("rtxremix", "untextured_entity_layer");


    /** The colour blend of vanilla's crumbling pipeline, which multiplies the surface under it. */
    private static final Optional<BlendFunction> CRUMBLING_BLEND = colorBlend(RenderPipelines.CRUMBLING);

    private RenderLayerUtils() {}

    /**
     * Cache of RenderLayer -> capturable texture. Most RenderLayer instances are reused,
     * but weak keys avoid retaining dynamic layers created by mods or skin features.
     */
    private static final Map<RenderType, Optional<ResourceLocation>> capturableTextureCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Cache of RenderLayer -> streamed-per-frame verdict, weak-keyed like {@link #capturableTextureCache}. */
    private static final Map<RenderType, Boolean> streamedPerFrameCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Returns the texture a captured layer is submitted under, or empty when Remix has
     * nothing to draw for the layer. Results are cached by layer identity.
     *
     * <p>Empty covers two cases. Untextured layers (shadow, debug, lines) carry no
     * material identity at all. Layers that pass the depth test unconditionally, the
     * see-through text of a name tag, are drawn over the whole scene in vanilla; no
     * placement in a ray-traced scene reproduces that, and vanilla draws the
     * depth-tested copy of the same text beside them, so their quads would only double
     * it.
     *
     * @param layer the render layer (typically from an entity renderer)
     * @return the texture identifier to capture under, or empty to skip the layer
     */
    static Optional<ResourceLocation> capturableTexture(RenderType layer) {
        return capturableTextureCache.computeIfAbsent(layer, RenderLayerUtils::capturableTextureUncached);
    }

    private static Optional<ResourceLocation> capturableTextureUncached(RenderType layer) {
        RenderPipeline pipeline = pipeline(layer);
        if (pipeline != null && ignoresDepth(pipeline)) {
            return Optional.empty();
        }
        return extractTexture(layer);
    }

    /** The layer's pipeline, or null for a mod's layer that draws without one. */
    private static @Nullable RenderPipeline pipeline(RenderType layer) {
        return layer instanceof RenderType.CompositeRenderType composite ? composite.renderPipeline : null;
    }

    /**
     * Whether a pipeline draws regardless of depth. Every world pipeline vanilla builds
     * sets a depth state; the see-through text pipelines leave it out entirely.
     */
    private static boolean ignoresDepth(RenderPipeline pipeline) {
        return pipeline.getDepthTestFunction() == DepthTestFunction.NO_DEPTH_TEST;
    }

    private static Optional<ResourceLocation> extractTexture(RenderType layer) {
        if (!(layer instanceof RenderType.CompositeRenderType composite)) {
            return Optional.empty();
        }
        RenderPipeline pipeline = composite.renderPipeline;
        // The end portal and gateway programs combine two textures in screen space
        // and their vertices carry position only; they draw with a baked texture.
        if (usesProgramOf(pipeline, RenderPipelines.END_PORTAL)) {
            return EndPortalSurface.PORTAL_TEXTURE;
        }
        if (usesProgramOf(pipeline, RenderPipelines.END_GATEWAY)) {
            return EndPortalSurface.GATEWAY_TEXTURE;
        }
        return composite.state.textureState instanceof RenderStateShard.TextureStateShard texture
                ? texture.cutoutTexture()
                : Optional.empty();
    }

    /**
     * Whether {@code pipeline} runs the same shader program as {@code reference}: the
     * same shaders under the same defines. Vanilla derives several pipelines from one
     * program that differ only in depth bias, blend or culling, the polygon-offset text
     * beside the plain text for instance, and they shade alike.
     */
    private static boolean usesProgramOf(@Nullable RenderPipeline pipeline, RenderPipeline reference) {
        return pipeline == reference
                || (pipeline != null
                && pipeline.getVertexShader().equals(reference.getVertexShader())
                        && pipeline.getFragmentShader().equals(reference.getFragmentShader())
                        && pipeline.getShaderDefines().equals(reference.getShaderDefines()));
    }

    /** The blend function of a pipeline's first colour target, or empty when it does not blend. */
    private static Optional<BlendFunction> colorBlend(@Nullable RenderPipeline pipeline) {
        return pipeline == null ? Optional.empty() : pipeline.getBlendFunction();
    }

    /**
     * How to read the layer's vertices, or empty when it draws primitives that
     * do not become triangles, such as lines.
     */
    static Optional<EntityTopology> topology(RenderType layer) {
        return switch (layer.mode()) {
            case QUADS -> Optional.of(EntityTopology.QUADS);
            case TRIANGLE_STRIP -> Optional.of(EntityTopology.TRIANGLE_STRIP);
            default -> Optional.empty();
        };
    }

    /**
     * Whether a layer that draws without a texture still carries geometry worth
     * submitting to Remix. The lead between a mob and its holder is the only such
     * layer vanilla draws.
     *
     * <p>Two conditions, both about what the layer can actually shade with.
     * Vertex colour is the only surface detail such a layer has, so a layer
     * without it carries nothing to submit; that excludes the water mask, which
     * exists to write depth. And of the untextured layers that do have colour,
     * the triangle strips are world geometry while the quads are screen
     * furniture such as the nameplate background, which should not become
     * scene geometry that lights and casts shadows.
     */
    static boolean isCapturableUntexturedLayer(RenderType layer) {
        // Only layers with no texture at all qualify: a textured layer that
        // capturableTexture declined must not re-enter capture through here.
        VertexFormat format = layer.format();
        return extractTexture(layer).isEmpty()
                && topology(layer).filter(t -> t == EntityTopology.TRIANGLE_STRIP).isPresent()
                && format != null
                && format.contains(VertexFormatElement.COLOR);
    }

    /**
     * Whether the layer's vertex content differs every frame, so no mesh built from
     * it can be shared across frames and none should be pooled.
     *
     * <p>Vanilla streams two kinds of geometry through an entity capture whose
     * vertices never repeat: triangle strips, which it computes from live positions
     * (the lead between a mob and its holder), and the beacon beam, whose texture
     * coordinate scrolls with world time. Everything else it draws is rigid: a
     * model part or baked quad whose pose changes while its local vertices do not.
     */
    static boolean isStreamedPerFrame(RenderType layer) {
        return streamedPerFrameCache.computeIfAbsent(layer, RenderLayerUtils::isStreamedPerFrameUncached);
    }

    private static boolean isStreamedPerFrameUncached(RenderType layer) {
        RenderPipeline pipeline = pipeline(layer);
        // The opaque and translucent beam pipelines run one program.
        boolean beaconBeamProgram = usesProgramOf(pipeline, RenderPipelines.BEACON_BEAM_OPAQUE)
                || usesProgramOf(pipeline, RenderPipelines.BEACON_BEAM_TRANSLUCENT);
        return classifyStreamedPerFrame(topology(layer).orElse(EntityTopology.QUADS), beaconBeamProgram);
    }

    static boolean classifyStreamedPerFrame(EntityTopology topology, boolean beaconBeamProgram) {
        return topology == EntityTopology.TRIANGLE_STRIP || beaconBeamProgram;
    }

    /**
     * Converts the layer's pipeline state into the material behavior that Remix
     * needs. This deliberately inspects shader programs and blend state rather than
     * render-layer names so mod-created layers built on the standard programs behave
     * correctly.
     *
     * <p>The block-breaking crack multiplies the surface under it, a blend Remix
     * has no material for. Its texels are either fully opaque grey or fully
     * transparent, so alpha blending them over the surface is the closest surface
     * behaviour and it is classified as translucent.
     *
     * <p>The beacon beam is light, not a lit surface: vanilla draws it unlit at
     * full brightness. Its translucent glow stays a blended emitter, while its
     * opaque core keeps the alpha-tested surface it had and glows as
     * {@link EntitySurfaceMode#EMISSIVE_CUTOUT}, so the core still occludes what is
     * behind it where the beam runs through glass.
     */
    static EntitySurfaceMode surfaceMode(RenderType layer) {
        RenderPipeline pipeline = pipeline(layer);
        // The baked end portal tile is opaque everywhere, so an alpha test would
        // only cost a texture read per hit.
        if (usesProgramOf(pipeline, RenderPipelines.END_PORTAL)
                || usesProgramOf(pipeline, RenderPipelines.END_GATEWAY)) {
            return EntitySurfaceMode.OPAQUE;
        }
        Optional<BlendFunction> blend = colorBlend(pipeline);
        return classifySurfaceMode(
                usesProgramOf(pipeline, RenderPipelines.EYES)
                        || usesProgramOf(pipeline, RenderPipelines.ENTITY_TRANSLUCENT_EMISSIVE),
                usesProgramOf(pipeline, RenderPipelines.BEACON_BEAM_OPAQUE)
                        || usesProgramOf(pipeline, RenderPipelines.BEACON_BEAM_TRANSLUCENT),
                blend.filter(BlendFunction.ADDITIVE::equals).isPresent(),
                blend.filter(BlendFunction.TRANSLUCENT::equals).isPresent()
                        || (blend.isPresent() && blend.equals(CRUMBLING_BLEND)),
                usesProgramOf(pipeline, RenderPipelines.ENTITY_SOLID),
                usesProgramOf(pipeline, RenderPipelines.TEXT)
                        || usesProgramOf(pipeline, RenderPipelines.TEXT_INTENSITY));
    }

    /**
     * The text programs blend in vanilla only so glyph edges antialias; what they draw,
     * glyphs, map pixels and map icons, is coverage whose texels are either there or
     * not. Cutout keeps those quads out of the blended path, so text and maps are opaque
     * hits that cast shadows and appear in reflections instead of ghosted decals.
     */
    static EntitySurfaceMode classifySurfaceMode(boolean emissiveProgram, boolean beaconBeamProgram,
                                                 boolean additiveTransparency,
                                                 boolean translucentTransparency, boolean solidProgram,
                                                 boolean textProgram) {
        if (beaconBeamProgram) {
            return translucentTransparency
                    ? EntitySurfaceMode.EMISSIVE : EntitySurfaceMode.EMISSIVE_CUTOUT;
        }
        if (emissiveProgram || additiveTransparency) {
            return EntitySurfaceMode.EMISSIVE;
        }
        if (textProgram) {
            return EntitySurfaceMode.CUTOUT;
        }
        if (translucentTransparency) {
            return EntitySurfaceMode.TRANSLUCENT;
        }
        if (solidProgram) {
            return EntitySurfaceMode.OPAQUE;
        }
        return EntitySurfaceMode.CUTOUT;
    }

    // ---- Enchantment glint ----

    /**
     * How a layer draws the enchantment glint.
     *
     * @param glintTexture the glint texture the layer samples
     * @param scale        the scale of the layer's glint texturing, see {@link GlintUv}
     * @param overlayOnly  whether the layer is the glint alone, drawn over geometry
     *                     another layer already drew ({@code RenderPipelines.GLINT}: armor,
     *                     tridents, shields), rather than an item's surface that the
     *                     collector captures together with the glint it owes
     * @param projected    whether the glint coordinates are projected from position, as
     *                     vanilla's special foil (compasses, clocks) projects them,
     *                     rather than read from the layer's UVs
     */
    record GlintLayer(ResourceLocation glintTexture, float scale, boolean overlayOnly, boolean projected) {}

    private static final GlintLayer ITEM_GLINT =
            new GlintLayer(ItemRenderer.ENCHANTED_GLINT_ITEM, GlintUv.ITEM_SCALE, false, false);
    private static final GlintLayer ITEM_SPECIAL_GLINT =
            new GlintLayer(ItemRenderer.ENCHANTED_GLINT_ITEM, GlintUv.ITEM_SCALE, false, true);

    /** The glint {@code ItemRenderer} draws over an item's quads, or null when it draws none. */
    static @Nullable GlintLayer itemGlint(ItemStackRenderState.FoilType foilType) {
        return switch (foilType) {
            case NONE -> null;
            case STANDARD -> ITEM_GLINT;
            case SPECIAL -> ITEM_SPECIAL_GLINT;
        };
    }

    private static final GlintLayer PART_GLINT =
            new GlintLayer(ItemRenderer.ENCHANTED_GLINT_ITEM, GlintUv.ENTITY_SCALE, false, false);

    /** The glint {@code ItemRenderer.getFoilBuffer} draws over a surface. */
    static GlintLayer partGlint(boolean sheeted) {
        return sheeted ? ITEM_GLINT : PART_GLINT;
    }

    /** The glint {@code ItemRenderer.getArmorFoilBuffer} draws over a piece of equipment. */
    static final GlintLayer ARMOR_GLINT =
            new GlintLayer(ItemRenderer.ENCHANTED_GLINT_ARMOR, GlintUv.ARMOR_SCALE, false, false);

    private static final Map<RenderType, Optional<GlintLayer>> glintCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * The glint {@code layer} is a pass of, or null for any other layer. Cached by layer
     * identity. Read from the render state rather than layer names, so a mod layer built
     * on vanilla's glint pipeline is recognised too.
     */
    static @Nullable GlintLayer glint(RenderType layer) {
        return glintCache.computeIfAbsent(layer, RenderLayerUtils::glintUncached).orElse(null);
    }

    private static Optional<GlintLayer> glintUncached(RenderType layer) {
        if (layer instanceof RenderType.CompositeRenderType composite
                && usesProgramOf(composite.renderPipeline, RenderPipelines.GLINT)) {
            return extractTexture(layer).map(texture ->
                    new GlintLayer(texture, glintScale(composite.state.states, texture), true, false));
        }
        return Optional.empty();
    }

    /**
     * The scale of vanilla's glint texturing. An unknown transform, from a mod, takes the
     * scale vanilla pairs with the glint texture it samples.
     */
    static float glintScale(List<RenderStateShard> states, ResourceLocation glintTexture) {
        if (states.contains(RenderStateShard.GLINT_TEXTURING)) return GlintUv.ITEM_SCALE;
        if (states.contains(RenderStateShard.ENTITY_GLINT_TEXTURING)) return GlintUv.ENTITY_SCALE;
        if (states.contains(RenderStateShard.ARMOR_ENTITY_GLINT_TEXTURING)) return GlintUv.ARMOR_SCALE;
        return ItemRenderer.ENCHANTED_GLINT_ARMOR.equals(glintTexture)
                ? GlintUv.ARMOR_SCALE
                : GlintUv.ITEM_SCALE;
    }
}
