/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the Remix output texture as a full-screen quad, without blending, on
 * Minecraft's main render target, after the world and first-person model have
 * been submitted and before the screen overlays and HUD.
 *
 * <p>Texels with zero alpha are not drawn. That is how {@link GlInterop} marks
 * a frame Remix has not written, and vanilla's frame then stays as it is.
 *
 * <p>Render thread only. It goes through the render device and a render
 * pipeline rather than raw GL draw state so the backend's cached GL state
 * stays valid. The shared Remix image is sampled in place through
 * {@link InteropGlTexture}, a device handle over the GL texture that never
 * deletes it, so no per-frame full-resolution copy is made. Sampling reads the
 * image's own internal format: when Remix shares {@code GL_SRGB8_ALPHA8}, the
 * texels are sRGB-decoded as 1.21.1, which bound the interop texture directly,
 * decoded them.
 */
public class TextureOverlay {

    private static final Logger LOGGER = LoggerFactory.getLogger(TextureOverlay.class);

    /**
     * Vanilla's {@code position_tex} shaders, which discard texels whose alpha
     * is zero, with no blending and no depth test or write.
     */
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("rtx_remix_renderer", "pipeline/remix_output"))
            .withVertexShader("core/position_tex")
            .withFragmentShader("core/position_tex")
            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withCull(false)
            .withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
            .withPrimitiveTopology(PrimitiveTopology.QUADS)
            .build();

    private static final Vector4f WHITE = new Vector4f(1.0f, 1.0f, 1.0f, 1.0f);

    private final Minecraft client;
    private final RenderSystem.AutoStorageIndexBuffer quadIndices =
            RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
    private ProjectionMatrixBuffer projection;
    private GpuBuffer quad;
    private InteropGlTexture texture;
    private GpuTextureView textureView;

    public TextureOverlay() {
        this.client = Minecraft.getInstance();
        LOGGER.info("TextureOverlay initialized");
    }

    /**
     * Renders a texture as a full-screen overlay.
     *
     * @param textureId The GL texture ID to render as full-screen overlay
     * @param width width of that texture in texels
     * @param height height of that texture in texels
     */
    public void render(int textureId, int width, int height) {
        if (textureId <= 0 || width <= 0 || height <= 0) {
            return;
        }

        if (client == null || client.getWindow() == null) {
            return;
        }

        try {
            renderTextureOverlay(textureId, width, height);
        } catch (Exception e) {
            LOGGER.error("Error rendering texture overlay", e);
        }
    }

    private void renderTextureOverlay(int texId, int width, int height) {
        RenderTarget mainTarget = client.gameRenderer.mainRenderTarget();
        GpuTextureView target = mainTarget.getColorTextureView();
        if (target == null) {
            return;
        }
        GpuDevice device = RenderSystem.getDevice();
        ensureResources(device, texId, width, height);

        // Clip-space corners under an identity projection and model-view. Standard
        // GL UVs, with (0,0) at the top left: the interop blit already corrects
        // the Vulkan image's orientation. Every buffer write happens before the
        // pass opens: the encoder rejects writes while a render pass is open.
        var projectionSlice = projection.getBuffer(new Matrix4f());
        var transformSlice = RenderSystem.getDynamicUniforms().writeTransform(new Matrix4f(), WHITE);
        var indexBuffer = quadIndices.getBuffer(6);
        try (RenderPass renderPass = device.createCommandEncoder()
                .createRenderPass(() -> "RTX Remix output", RenderPassLayouts.COLOR_ONLY, target)) {
            renderPass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE, renderPass.activeSubpass()));
            renderPass.setUniform("Projection", projectionSlice);
            renderPass.setUniform("DynamicTransforms", transformSlice);
            // position_tex discards texels whose alpha is zero, which is what
            // keeps a frame Remix has not written out of the composite.
            renderPass.setUniform(
                    "Sampler0",
                    textureView,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            renderPass.setVertexBuffer(0, quad.slice());
            renderPass.setIndexBuffer(indexBuffer, quadIndices.type());
            renderPass.drawIndexed(6, 1, 0, 0, 0);
        }
    }

    private void ensureResources(GpuDevice device, int texId, int width, int height) {
        if (projection == null) {
            projection = new ProjectionMatrixBuffer("RTX Remix output");
        }
        if (quad == null) {
            VertexFormat format = DefaultVertexFormat.POSITION_TEX;
            try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(4 * format.getVertexSize())) {
                BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.QUADS, format);
                builder.addVertex(-1.0f,  1.0f, 0.0f).setUv(0.0f, 0.0f);
                builder.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 1.0f);
                builder.addVertex( 1.0f, -1.0f, 0.0f).setUv(1.0f, 1.0f);
                builder.addVertex( 1.0f,  1.0f, 0.0f).setUv(1.0f, 0.0f);
                try (MeshData mesh = builder.buildOrThrow()) {
                    quad = device.createBuffer(
                            () -> "RTX Remix output quad", GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer());
                }
            }
        }
        // GlInterop reallocates its image, under a new GL name, when the size or format changes.
        if (texture == null || texture.glId() != texId
                || texture.getWidth(0) != width || texture.getHeight(0) != height) {
            closeTexture();
            texture = new InteropGlTexture(texId, width, height);
            textureView = device.createTextureView(texture);
        }
    }

    private void closeTexture() {
        if (textureView != null) {
            textureView.close();
            textureView = null;
        }
        if (texture != null) {
            texture.close();
            texture = null;
        }
    }

    /**
     * Cleans up resources.
     */
    public void shutdown() {
        closeTexture();
        if (quad != null) {
            quad.close();
            quad = null;
        }
        if (projection != null) {
            projection.close();
            projection = null;
        }
        LOGGER.info("TextureOverlay shutdown");
    }
}
