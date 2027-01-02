/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import java.nio.ByteBuffer;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws block icons in the GUI with the blocks' RTX materials while RTX is on.
 *
 * <p>Minecraft draws an icon once into its GUI item atlas and then only copies it, so this costs nothing per frame:
 * the quads of a 3D block icon go to a pipeline that differs from Minecraft's in its shader alone. Everything drawn
 * over an icon, and every other use of an item model, stays Minecraft's.
 *
 * <p>Render thread only.
 */
public final class BlockIcons {
    private static final Logger LOGGER = LoggerFactory.getLogger(BlockIcons.class);
    private static final String NAMESPACE = "rtx-remix-renderer";
    private static final Identifier COLOUR = id("block_icon/colour");
    private static final Identifier SURFACE = id("block_icon/surface");
    private static final Identifier BOUNDS = id("block_icon/bounds");
    private static final BindGroupLayout TILES = BindGroupLayout.builder()
            .withUniform("IconColour", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("IconSurface", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("IconBounds", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    private static BlockIconTiles uploaded;
    /** The tiles the GUI item atlas was drawn with, or null while its icons are Minecraft's. */
    private static BlockIconTiles shown;
    private static boolean failed;
    private static boolean drawingBlockIcon;
    private static RenderType cutout;
    private static RenderType translucent;

    private BlockIcons() {}

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(NAMESPACE, path);
    }

    /** Called before the GUI draws its icons. @return whether the icons already drawn are out of date */
    public static boolean refresh() {
        BlockIconTiles wanted = BlockIconTiles.isEnabled() && MinecraftRuntime.isRtxEnabled() && !failed
                ? BlockIconTiles.latest() : null;
        if (wanted != null && wanted != uploaded) {
            try {
                upload(wanted);
            } catch (RuntimeException e) {
                failed = true;
                wanted = null;
                LOGGER.error("Block icons stay as Minecraft draws them: their textures or shader failed", e);
            }
        }
        boolean changed = wanted != shown;
        shown = wanted;
        return changed;
    }

    public static void beginIcon(boolean blockLight) {
        drawingBlockIcon = blockLight && shown != null;
    }

    public static void endIcon() {
        drawingBlockIcon = false;
    }

    /**
     * The overlay coordinates that carry the sprite's tile to the shader, or -1 when this quad is not one for
     * {@link #renderType}.
     */
    public static int tileCoords(BakedQuad.MaterialInfo material) {
        if (!drawingBlockIcon || renderType(material) == null) {
            return -1;
        }
        TextureAtlasSprite sprite = material.sprite();
        int tile = shown.tile(sprite.contents().name());
        return tile < 0 ? -1 : tile | (shown.isAnimated(tile) ? 1 << 16 : 0);
    }

    /** The pipeline for a quad on one of Minecraft's two plain block item sheets, or null for any other. */
    public static RenderType renderType(BakedQuad.MaterialInfo material) {
        if (material.itemRenderType() == Sheets.cutoutBlockItemSheet()) {
            return cutout;
        }
        return material.itemRenderType() == Sheets.translucentBlockItemSheet() ? translucent : null;
    }

    private static void upload(BlockIconTiles tiles) {
        long started = System.nanoTime();
        int width = tiles.width();
        int height = tiles.height();
        register(COLOUR, width, height, tiles.colour());
        register(SURFACE, width, height, tiles.surface());
        register(BOUNDS, tiles.tableWidth(), tiles.tableHeight(), tiles.table());
        tiles.release();
        uploaded = tiles;
        if (cutout == null) {
            cutout = create("cutout", Sheets.cutoutBlockItemSheet());
            translucent = create("translucent", Sheets.translucentBlockItemSheet());
        }
        // Compiled here, while the world loads, rather than in the frame that first opens an inventory.
        for (RenderType type : new RenderType[] {cutout, translucent}) {
            RenderSystem.getCompiledPipeline(type.nonOitPipeline, RenderPassLayouts.COLOR_DEPTH.subpass(0));
        }
        LOGGER.info("Block icons: {}x{} texels, {} MB of video memory, in {} ms", width, height,
                width * height * 8L >> 20, (System.nanoTime() - started) / 1_000_000L);
    }

    private static void register(Identifier id, int width, int height, byte[] rgba) {
        ByteBuffer texels = MemoryUtil.memAlloc(rgba.length).put(rgba).flip();
        try {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(
                    id.toString(), GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, width, height, 1, 1);
            device.createCommandEncoder().writeToTexture(texture, texels, 0, 0, 0, 0, width, height);
            var textures = Minecraft.getInstance().getTextureManager();
            if (uploaded != null && textures.getTexture(id) instanceof Tiles old) {
                old.view.close();
                old.texture.close();
            }
            textures.registerProvider(id, new ExternalTextureProvider(
                    new Tiles(texture, device.createTextureView(texture)), (name, folder) -> {}));
        } finally {
            MemoryUtil.memFree(texels);
        }
    }

    private record Tiles(GpuTexture texture, GpuTextureView view) implements TextureHandle {
        @Override
        public GpuTextureView textureView() {
            return view;
        }

        @Override
        public GpuSampler sampler() {
            return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        }
    }

    /** Minecraft's own pipeline state around the icon shader, so depth, blending, and culling cannot differ. */
    private static RenderType create(String name, RenderType vanilla) {
        RenderPipeline source = vanilla.nonOitPipeline;
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(id("pipeline/block_icon_" + name))
                .withVertexShader(id("core/block_icon"))
                .withFragmentShader(id("core/block_icon"))
                .withShaderDefine("ALPHA_CUTOUT", Float.parseFloat(
                        Objects.requireNonNull(source.getShaderDefines().values().get("ALPHA_CUTOUT"))))
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.LIGHTING)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withBindGroupLayout(TILES)
                .withColorTargetState(source.getColorTargetStates().get(0))
                .withDepthStencilState(source.getDepthStencilState())
                .withPolygonMode(source.getPolygonMode())
                .withCull(source.isCull())
                .withVertexBinding(0, source.getVertexFormatBinding(0))
                .withPrimitiveTopology(source.getPrimitiveTopology());
        RenderSetup.RenderSetupBuilder setup = RenderSetup.nonOitBuilder(builder.build())
                .withTexture("Sampler0", TextureAtlas.LOCATION_BLOCKS)
                .withTexture("IconColour", COLOUR)
                .withTexture("IconSurface", SURFACE)
                .withTexture("IconBounds", BOUNDS);
        if (vanilla.sortOnUpload()) {
            setup.sortOnUpload();
        }
        return RenderType.create("rtx_remix_block_icon_" + name, setup.createRenderSetup());
    }
}
