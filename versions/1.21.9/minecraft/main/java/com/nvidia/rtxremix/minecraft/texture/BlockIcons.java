/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-ResourceLocation: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ARGB;
import org.joml.Vector3f;
import org.joml.Vector4f;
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
    private static final ResourceLocation COLOUR = id("block_icon/colour");
    private static final ResourceLocation SURFACE = id("block_icon/surface");
    private static final ResourceLocation BOUNDS = id("block_icon/bounds");

    /** Both of Minecraft's shaders for block items use it, one as a define and one written out. */
    private static final float ALPHA_CUTOUT = 0.1f;

    private static BlockIconTiles uploaded;
    /** The tiles the GUI item atlas was drawn with, or null while its icons are Minecraft's. */
    private static BlockIconTiles shown;
    private static boolean failed;
    private static boolean drawingBlockIcon;
    private static RenderType cutout;
    private static RenderType translucent;
    /** While the quads of one icon go to {@link #cutout} or {@link #translucent}. */
    private static boolean drawingQuads;
    private static final List<RenderPipeline> pipelines = new ArrayList<>();

    private BlockIcons() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NAMESPACE, path);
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
        drawingQuads = false;
    }

    /**
     * The pipeline for an icon's quads, or {@code vanilla} unless they are plain block quads that all have a tile.
     * {@link #drawQuads} then writes them.
     */
    public static RenderType renderType(RenderType vanilla, List<BakedQuad> quads) {
        drawingQuads = false;
        if (!drawingBlockIcon) {
            return vanilla;
        }
        RenderType type = vanilla == Sheets.cutoutBlockSheet() ? cutout
                : vanilla == Sheets.translucentItemSheet() ? translucent : null;
        if (type == null) {
            return vanilla;
        }
        for (BakedQuad quad : quads) {
            if (shown.tile(quad.sprite().contents().name()) < 0) {
                return vanilla;
            }
        }
        drawingQuads = true;
        return type;
    }

    /**
     * Writes an icon's quads as Minecraft does, with the sprite's tile for the shader in the overlay coordinates.
     *
     * @return false when {@link #renderType} left these quads to Minecraft
     */
    public static boolean drawQuads(
            PoseStack pose, VertexConsumer vertices, List<BakedQuad> quads, int[] tints, int light) {
        if (!drawingQuads) {
            return false;
        }
        drawingQuads = false;
        for (BakedQuad quad : quads) {
            int index = quad.tintIndex();
            int tint = quad.isTinted() && index >= 0 && index < tints.length ? tints[index] : -1;
            int tile = shown.tile(quad.sprite().contents().name());
            vertices.putBulkData(pose.last(), quad, ARGB.red(tint) / 255.0f, ARGB.green(tint) / 255.0f,
                    ARGB.blue(tint) / 255.0f, ARGB.alpha(tint) / 255.0f, light,
                    tile | (shown.isAnimated(tile) ? 1 << 16 : 0));
        }
        return true;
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
            cutout = create("cutout", RenderPipelines.ENTITY_CUTOUT, false);
            translucent = create("translucent", RenderPipelines.ITEM_ENTITY_TRANSLUCENT_CULL, true);
        }
        // Compiled here, while the world loads, rather than in the frame that first opens an inventory.
        for (RenderPipeline pipeline : pipelines) {
            if (!RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) {
                throw new IllegalStateException("The block icon shader did not compile");
            }
        }
        LOGGER.info("Block icons: {}x{} texels, {} MB of video memory, in {} ms", width, height,
                width * height * 8L >> 20, (System.nanoTime() - started) / 1_000_000L);
    }

    private static void register(ResourceLocation id, int width, int height, byte[] rgba) {
        ByteBuffer texels = MemoryUtil.memAlloc(rgba.length).put(rgba).flip();
        try {
            GpuDevice device = RenderSystem.getDevice();
            GpuTexture texture = device.createTexture(
                    id.toString(), GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    TextureFormat.RGBA8, width, height, 1, 1);
            device.createCommandEncoder().writeToTexture(
                    texture, texels, NativeImage.Format.RGBA, 0, 0, 0, 0, width, height);
            // Registering closes the texture that had this name.
            Minecraft.getInstance().getTextureManager().register(
                    id, new Tiles(texture, device.createTextureView(texture)));
        } finally {
            MemoryUtil.memFree(texels);
        }
    }

    private static final class Tiles extends AbstractTexture {
        Tiles(GpuTexture texture, GpuTextureView view) {
            this.texture = texture;
            textureView = view;
            setClamp(true);
            setFilter(false, false);
        }
    }

    /** Minecraft's own pipeline state around the icon shader, so depth, blending, and culling cannot differ. */
    private static RenderType create(String name, RenderPipeline source, boolean sorted) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(id("pipeline/block_icon_" + name))
                .withVertexShader(id("core/block_icon"))
                .withFragmentShader(id("core/block_icon"))
                .withShaderDefine("ALPHA_CUTOUT", ALPHA_CUTOUT)
                .withUniform("Projection", UniformType.UNIFORM_BUFFER)
                .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
                .withUniform("Lighting", UniformType.UNIFORM_BUFFER)
                .withSampler("Sampler0")
                .withSampler("IconColour")
                .withSampler("IconSurface")
                .withSampler("IconBounds")
                .withDepthTestFunction(source.getDepthTestFunction())
                .withDepthWrite(source.isWriteDepth())
                .withColorWrite(source.isWriteColor(), source.isWriteAlpha())
                .withPolygonMode(source.getPolygonMode())
                .withCull(source.isCull())
                .withVertexFormat(source.getVertexFormat(), source.getVertexFormatMode());
        source.getBlendFunction().ifPresentOrElse(builder::withBlend, builder::withoutBlend);
        RenderPipeline pipeline = builder.build();
        pipelines.add(pipeline);
        return new IconRenderType("rtx_remix_block_icon_" + name, pipeline, sorted);
    }

    /** Draws into the GUI item atlas, which is the render system's output override while icons are drawn. */
    private static final class IconRenderType extends RenderType {
        private final RenderPipeline pipeline;

        IconRenderType(String name, RenderPipeline pipeline, boolean sorted) {
            super(name, 1536, false, sorted, () -> {}, () -> {});
            this.pipeline = pipeline;
        }

        @Override
        public VertexFormat format() {
            return pipeline.getVertexFormat();
        }

        @Override
        public VertexFormat.Mode mode() {
            return pipeline.getVertexFormatMode();
        }

        @Override
        public RenderPipeline pipeline() {
            return pipeline;
        }

        @Override
        public void draw(MeshData mesh) {
            try (mesh) {
                GpuBufferSlice transforms = RenderSystem.getDynamicUniforms().writeTransform(
                        RenderSystem.getModelViewMatrix(), new Vector4f(1.0f, 1.0f, 1.0f, 1.0f),
                        new Vector3f(), RenderSystem.getTextureMatrix(), RenderSystem.getShaderLineWidth());
                VertexFormat format = pipeline.getVertexFormat();
                GpuBuffer vertices = format.uploadImmediateVertexBuffer(mesh.vertexBuffer());
                GpuBuffer indices;
                VertexFormat.IndexType indexType;
                if (mesh.indexBuffer() == null) {
                    var sequential = RenderSystem.getSequentialBuffer(mesh.drawState().mode());
                    indices = sequential.getBuffer(mesh.drawState().indexCount());
                    indexType = sequential.type();
                } else {
                    indices = format.uploadImmediateIndexBuffer(mesh.indexBuffer());
                    indexType = mesh.drawState().indexType();
                }
                var textures = Minecraft.getInstance().getTextureManager();
                try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                        () -> "Block icon", RenderSystem.outputColorTextureOverride, OptionalInt.empty(),
                        RenderSystem.outputDepthTextureOverride, OptionalDouble.empty())) {
                    pass.setPipeline(pipeline);
                    var scissor = RenderSystem.getScissorStateForRenderTypeDraws();
                    if (scissor.enabled()) {
                        pass.enableScissor(scissor.x(), scissor.y(), scissor.width(), scissor.height());
                    }
                    RenderSystem.bindDefaultUniforms(pass);
                    pass.setUniform("DynamicTransforms", transforms);
                    pass.setVertexBuffer(0, vertices);
                    pass.bindSampler("Sampler0", textures.getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView());
                    pass.bindSampler("IconColour", textures.getTexture(COLOUR).getTextureView());
                    pass.bindSampler("IconSurface", textures.getTexture(SURFACE).getTextureView());
                    pass.bindSampler("IconBounds", textures.getTexture(BOUNDS).getTextureView());
                    pass.setIndexBuffer(indices, indexType);
                    pass.drawIndexed(0, 0, mesh.drawState().indexCount(), 1);
                }
            }
        }
    }
}
