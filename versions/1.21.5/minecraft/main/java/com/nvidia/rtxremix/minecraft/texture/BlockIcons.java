/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws block icons in the GUI with the blocks' RTX materials while RTX is on.
 *
 * <p>This version draws every icon again in every frame, each with a draw call of its own. The quads of a 3D block
 * icon go to a render type that differs from Minecraft's in its shader alone, so the number of draw calls stays the
 * same. Everything drawn over an icon, and every other use of an item model, stays Minecraft's.
 *
 * <p>Render thread only.
 */
public final class BlockIcons {
    private static final Logger LOGGER = LoggerFactory.getLogger(BlockIcons.class);
    /** Both of Minecraft's shaders for block items use it, one as a define and one written out. */
    private static final float ALPHA_CUTOUT = 0.1f;

    private static BlockIconTiles uploaded;
    /** The tiles to draw with, or null while the icons are Minecraft's. */
    private static BlockIconTiles shown;
    private static boolean failed;
    private static GpuTexture colour;
    private static GpuTexture surface;
    private static GpuTexture bounds;
    private static RenderType cutout;
    private static RenderType translucent;
    private static boolean drawingBlockIcon;
    /** Where the quads of the icon's current layer go, or null when Minecraft draws them. */
    private static MultiBufferSource buffers;
    private static RenderType type;

    private BlockIcons() {}

    /** Called at the start of every frame, so that new tiles are ready before an icon needs them. */
    public static void refresh() {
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
        shown = wanted;
    }

    public static void beginIcon(boolean blockLight) {
        drawingBlockIcon = blockLight && shown != null;
        buffers = null;
    }

    public static void endIcon() {
        drawingBlockIcon = false;
        buffers = null;
    }

    /** Notes the render type Minecraft chose for the quads that come next. */
    public static void beginQuads(MultiBufferSource source, RenderType vanilla, boolean foil) {
        if (!drawingBlockIcon) {
            return;
        }
        type = vanilla == Sheets.cutoutBlockSheet() ? cutout
                : vanilla == Sheets.translucentItemSheet() ? translucent : null;
        // An enchanted icon keeps Minecraft's render type, which draws the glint.
        buffers = type == null || foil ? null : source;
    }

    /**
     * Writes an icon's quads as Minecraft does, with the sprite's tile for the shader in the overlay coordinates.
     *
     * @return false when Minecraft has to draw these quads
     */
    public static boolean drawQuads(PoseStack pose, List<BakedQuad> quads, ToIntFunction<BakedQuad> tints, int light) {
        if (buffers == null) {
            return false;
        }
        for (BakedQuad quad : quads) {
            if (shown.tile(quad.sprite().contents().name()) < 0) {
                return false;
            }
        }
        VertexConsumer vertices = buffers.getBuffer(type);
        for (BakedQuad quad : quads) {
            int tint = quad.isTinted() ? tints.applyAsInt(quad) : -1;
            int tile = shown.tile(quad.sprite().contents().name());
            vertices.putBulkData(pose.last(), quad, (tint >> 16 & 0xFF) / 255.0f, (tint >> 8 & 0xFF) / 255.0f,
                    (tint & 0xFF) / 255.0f, (tint >>> 24) / 255.0f, light, tile | (shown.isAnimated(tile) ? 1 << 16 : 0));
        }
        return true;
    }

    private static void upload(BlockIconTiles tiles) {
        long started = System.nanoTime();
        int width = tiles.width();
        int height = tiles.height();
        colour = texture(colour, "colour", width, height, tiles.colour());
        surface = texture(surface, "surface", width, height, tiles.surface());
        bounds = texture(bounds, "bounds", tiles.tableWidth(), tiles.tableHeight(), tiles.table());
        tiles.release();
        uploaded = tiles;
        if (cutout == null) {
            cutout = create("cutout", RenderPipelines.ENTITY_CUTOUT, false);
            translucent = create("translucent", RenderPipelines.ITEM_ENTITY_TRANSLUCENT_CULL, true);
        }
        LOGGER.info("Block icons: {}x{} texels, {} MB of video memory, in {} ms", width, height,
                width * height * 8L >> 20, (System.nanoTime() - started) / 1_000_000L);
    }

    private static GpuTexture texture(GpuTexture old, String name, int width, int height, byte[] rgba) {
        ByteBuffer texels = MemoryUtil.memAlloc(rgba.length).put(rgba).flip();
        try {
            GpuTexture texture = RenderSystem.getDevice().createTexture(
                    "rtx-remix-renderer:block_icon/" + name, TextureFormat.RGBA8, width, height, 1);
            texture.setTextureFilter(FilterMode.NEAREST, false);
            RenderSystem.getDevice().createCommandEncoder().writeToTexture(
                    texture, texels.asIntBuffer(), NativeImage.Format.RGBA, 0, 0, 0, width, height);
            if (old != null) {
                old.close();
            }
            return texture;
        } finally {
            MemoryUtil.memFree(texels);
        }
    }

    /** Minecraft's own pipeline state around the icon shader, so depth, blending, and culling cannot differ. */
    private static RenderType create(String name, RenderPipeline source, boolean sorted) {
        RenderPipeline.Builder builder = RenderPipeline.builder()
                .withLocation(id("pipeline/block_icon_" + name))
                .withVertexShader(id("core/block_icon"))
                .withFragmentShader(id("core/block_icon"))
                .withShaderDefine("ALPHA_CUTOUT", ALPHA_CUTOUT)
                .withUniform("ModelViewMat", UniformType.MATRIX4X4)
                .withUniform("ProjMat", UniformType.MATRIX4X4)
                .withUniform("ColorModulator", UniformType.VEC4)
                .withUniform("Light0_Direction", UniformType.VEC3)
                .withUniform("Light1_Direction", UniformType.VEC3)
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
        // Compiled here, while the world loads, rather than in the frame that first opens an inventory.
        if (!RenderSystem.getDevice().precompilePipeline(pipeline).isValid()) {
            throw new IllegalStateException("The block icon shader did not compile");
        }
        return new IconRenderType("rtx_remix_block_icon_" + name, pipeline, sorted);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("rtx-remix-renderer", path);
    }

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
        public RenderTarget getRenderTarget() {
            return Minecraft.getInstance().getMainRenderTarget();
        }

        @Override
        public RenderPipeline getRenderPipeline() {
            return pipeline;
        }

        @Override
        public void draw(MeshData mesh) {
            try (mesh) {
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
                RenderTarget target = getRenderTarget();
                try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                        target.getColorTexture(), OptionalInt.empty(), target.getDepthTexture(),
                        OptionalDouble.empty())) {
                    pass.setPipeline(pipeline);
                    pass.setVertexBuffer(0, vertices);
                    if (RenderSystem.SCISSOR_STATE.isEnabled()) {
                        pass.enableScissor(RenderSystem.SCISSOR_STATE);
                    }
                    pass.bindSampler("Sampler0", Minecraft.getInstance().getTextureManager()
                            .getTexture(TextureAtlas.LOCATION_BLOCKS).getTexture());
                    pass.bindSampler("IconColour", colour);
                    pass.bindSampler("IconSurface", surface);
                    pass.bindSampler("IconBounds", bounds);
                    pass.setIndexBuffer(indices, indexType);
                    pass.drawIndexed(0, mesh.drawState().indexCount());
                }
            }
        }
    }
}
