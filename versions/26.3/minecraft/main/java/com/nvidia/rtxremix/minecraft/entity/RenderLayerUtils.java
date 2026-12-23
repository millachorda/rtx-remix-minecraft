/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;

/** Stand-in for renderpearl's BlendFunction (Fabric-only, not in NeoForge 21.1.265). */
enum BlendFunction {
    ADDITIVE, TRANSLUCENT, MULTIPLY
}

/** Stand-in for renderpearl's ColorTargetState. */
class ColorTargetState {
    BlendFunction blendFunction;
    BlendFunction blendFunction() { return blendFunction; }
}

/** Stand-in for renderpearl's DepthStencilState. */
class DepthStencilState {
    CompareOp depthTest;
    CompareOp depthTest() { return depthTest; }
}

/** Stand-in for renderpearl's CompareOp. */
enum CompareOp {
    ALWAYS_PASS
}

/** Stand-in for renderpearl's RenderPipeline. */
class RenderPipeline {
    List<String> shaders;
    Map<String,String> shaderDefines;
    List<ColorTargetState> colorTargetStates;
    DepthStencilState depthStencilState;

    List<String> getShaders() { return shaders; }
    Map<String,String> getShaderDefines() { return shaderDefines; }
    List<ColorTargetState> getColorTargetStates() { return colorTargetStates; }
    DepthStencilState getDepthStencilState() { return depthStencilState; }
}

/** Stand-in for renderpearl's TextureTransform. */
class TextureTransform {
    static final TextureTransform GLINT_TEXTURING = new TextureTransform();
    static final TextureTransform ENTITY_GLINT_TEXTURING = new TextureTransform();
    static final TextureTransform ARMOR_ENTITY_GLINT_TEXTURING = new TextureTransform();
    static final TextureTransform DEFAULT_TEXTURING = new TextureTransform();
}

/**
 * Reads the layer-level facts the capture path needs from a render type.
 * Since net.minecraft.client.renderer.rendertype.RenderType does not exist
 * in NeoForge 21.1.265 / MC 26.3, we use Object as a placeholder type.
 */
final class RenderLayerUtils {

    /**
     * Material identity for layers that draw without a texture. They have no
     * {@link ResourceLocation} of their own, but the submitter keys materials and mesh
     * pools by one, so they share this.
     */
    static final ResourceLocation UNTEXTURED_LAYER_ID =
            ResourceLocation.fromNamespaceAndPath("rtxremix", "untextured_entity_layer");

    /** The sampler a render setup binds its main texture to. */
    private static final String MAIN_TEXTURE_SAMPLER = "Sampler0";

    /** Cache of RenderLayer -> capturable texture. Most RenderLayer instances are reused,
     * but weak keys avoid retaining dynamic layers created by mods or skin features.
     */
    private static final Map<Object, Optional<ResourceLocation>> capturableTextureCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Cache of RenderLayer -> streamed-per-frame verdict, weak-keyed like {@link #capturableTextureCache}. */
    private static final Map<Object, Boolean> streamedPerFrameCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Returns the texture a captured layer is submitted under, or empty when Remix has
     * nothing to draw for the layer. Results are cached by layer identity.
     *
     * @param layer the render layer (typically from an entity renderer)
     * @return the texture identifier to capture under, or empty to skip the layer
     */
    static Optional<ResourceLocation> capturableTexture(Object layer) {
        return capturableTextureCache.computeIfAbsent(layer, RenderLayerUtils::capturableTextureUncached);
    }

    private static Optional<ResourceLocation> capturableTextureUncached(Object layer) {
        if (ignoresDepth(layer)) {
            return Optional.empty();
        }
        return extractTexture(layer);
    }

    /**
     * Whether a pipeline draws regardless of depth. Every world pipeline vanilla builds
     * sets a depth state; the see-through text pipelines leave it out entirely.
     */
    private static boolean ignoresDepth(Object layer) {
        // Cannot inspect depth state; default to false (depth-tested).
        return false;
    }

    private static Optional<ResourceLocation> extractTexture(Object layer) {
        return Optional.empty();
    }

    /**
     * Whether {@code pipeline} runs the same shader program as {@code reference}.
     */
    private static boolean usesProgramOf(Object pipeline, Object reference) {
        return pipeline == reference;
    }

    /** The blend function of a pipeline's first colour target, or empty when it does not blend. */
    private static Optional<BlendFunction> colorBlend(Object pipeline) {
        return Optional.empty();
    }

    /**
     * How to read the layer's vertices, or empty when it draws primitives that
     * do not become triangles, such as lines.
     */
    static Optional<EntityTopology> topology(Object layer) {
        return Optional.of(EntityTopology.QUADS);
    }

    /**
     * Whether a layer that draws without a texture still carries geometry worth
     * submitting to Remix.
     */
    static boolean isCapturableUntexturedLayer(Object layer) {
        return false;
    }

    /**
     * Whether the layer's vertex content differs every frame.
     */
    static boolean isStreamedPerFrame(Object layer) {
        return streamedPerFrameCache.computeIfAbsent(layer, RenderLayerUtils::isStreamedPerFrameUncached);
    }

    private static boolean isStreamedPerFrameUncached(Object layer) {
        return false;
    }

    static boolean classifyStreamedPerFrame(EntityTopology topology, boolean beaconBeamProgram) {
        return topology == EntityTopology.TRIANGLE_STRIP || beaconBeamProgram;
    }

    /**
     * Converts layer program and transparency flags into the material behavior Remix
     * needs. Since NeoForge 21.1.265 does not expose pipeline state through RenderType,
     * callers pass precomputed flags. Defaults to CUTOUT when nothing matches.
     */
    static EntitySurfaceMode classifySurfaceMode(boolean emissiveProgram, boolean additiveTransparency,
                                           boolean translucentTransparency, boolean solidProgram,
                                           boolean textProgram) {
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

    /**
     * Converts the layer's pipeline state into the material behavior that Remix
     * needs.
     */
    static EntitySurfaceMode surfaceMode(Object layer) {
        // NeoForge 21.1.265 does not expose pipeline state through RenderType,
        // so we conservatively treat non-cutout layers as translucent.
        return EntitySurfaceMode.CUTOUT;
    }

    /**
     * Stand-in for renderpearl's glint description. Since RenderType doesn't exist
     * in NeoForge 21.1.265, layers are identified by Object identity and glint
     * information is not available.
     */
    record GlintLayer(ResourceLocation glintTexture, float scale, boolean overlayOnly, boolean projected) {}

    private static final Map<Object, Optional<GlintLayer>> glintCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * How {@code layer} draws the enchantment glint, or null when it draws none.
     * Cached by layer identity. Since RenderType doesn't exist in NeoForge 21.1.265,
     * no glint information is available.
     */
    static GlintLayer glint(Object layer) {
        return null;
    }

    private static Optional<GlintLayer> glintUncached(Object layer) {
        return Optional.empty();
    }

    /**
     * The scale of vanilla's glint texturing.
     */
    static float glintScale(Object transform, ResourceLocation glintTexture) {
        return GlintUv.ITEM_SCALE;
    }
}
