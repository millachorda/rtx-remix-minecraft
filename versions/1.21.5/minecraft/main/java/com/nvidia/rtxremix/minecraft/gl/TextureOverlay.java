/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import java.util.OptionalInt;
import net.minecraft.resources.ResourceLocation;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws the Remix output texture as a full-screen quad, without blending, on
 * Minecraft's main framebuffer, after the world and first-person model have
 * been submitted and before the screen overlays and HUD.
 *
 * <p>Texels with zero alpha are not drawn. That is how {@link GlInterop} marks
 * a frame Remix has not written, and vanilla's frame then stays as it is.
 *
 * <p>Render thread only. It goes through {@code RenderSystem} and
 * {@code Tessellator} rather than raw GL so the surrounding vanilla render
 * state stays valid.
 */
public class TextureOverlay {
    
    private static final Logger LOGGER = LoggerFactory.getLogger(TextureOverlay.class);

    /**
     * Vanilla's {@code position_tex} shaders with no blending and no depth test or write:
     * the Remix image replaces vanilla's output rather than mixing with it.
     */
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(ResourceLocation.fromNamespaceAndPath(
                    MinecraftPlatform.RESOURCE_NAMESPACE, "pipeline/remix_output"))
            .withVertexShader("core/position_tex")
            .withFragmentShader("core/position_tex")
            .withSampler("Sampler0")
            .withUniform("ModelViewMat", UniformType.MATRIX4X4)
            .withUniform("ProjMat", UniformType.MATRIX4X4)
            .withUniform("ColorModulator", UniformType.VEC4)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .withVertexFormat(DefaultVertexFormat.POSITION_TEX, VertexFormat.Mode.QUADS)
            .build();
    
    private final Minecraft client;
    
    public TextureOverlay() {
        this.client = Minecraft.getInstance();
        LOGGER.info("TextureOverlay initialized");
    }
    
    /**
     * Renders a texture as a full-screen overlay.
     * 
     * @param textureId The GL texture ID to render as full-screen overlay
     */
    public void render(int textureId) {
        if (textureId <= 0) {
            return;
        }
        
        if (client == null || client.getWindow() == null) {
            return;
        }
        
        try {
            renderTextureOverlay(textureId);
        } catch (Exception e) {
            LOGGER.error("Error rendering texture overlay", e);
        }
    }
    
    private void renderTextureOverlay(int texId) {
        RenderTarget target = client.getMainRenderTarget();

        // The built-in uniforms read the projection, model-view and color from
        // RenderSystem. Clip-space corners go through identity matrices.
        Matrix4f savedProjection = RenderSystem.getProjectionMatrix();
        ProjectionType savedProjectionType = RenderSystem.getProjectionType();
        RenderSystem.setProjectionMatrix(new Matrix4f(), ProjectionType.ORTHOGRAPHIC);
        RenderSystem.getModelViewStack().pushMatrix();
        RenderSystem.getModelViewStack().identity();
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

        // Standard GL UVs, with (0,0) at the top left: the interop blit already
        // corrects the Vulkan image's orientation.
        BufferBuilder bufferBuilder = Tesselator.getInstance()
            .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        bufferBuilder.addVertex(-1.0f,  1.0f, 0.0f).setUv(0.0f, 0.0f);
        bufferBuilder.addVertex(-1.0f, -1.0f, 0.0f).setUv(0.0f, 1.0f);
        bufferBuilder.addVertex( 1.0f, -1.0f, 0.0f).setUv(1.0f, 1.0f);
        bufferBuilder.addVertex( 1.0f,  1.0f, 0.0f).setUv(1.0f, 0.0f);

        try (MeshData mesh = bufferBuilder.buildOrThrow()) {
            GpuBuffer vertices = DefaultVertexFormat.POSITION_TEX
                    .uploadImmediateVertexBuffer(mesh.vertexBuffer());
            RenderSystem.AutoStorageIndexBuffer indices =
                    RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            GpuBuffer indexBuffer = indices.getBuffer(6);
            try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder()
                    .createRenderPass(target.getColorTexture(), OptionalInt.empty())) {
                renderPass.setPipeline(PIPELINE);
                // position_tex discards texels whose alpha is zero, which is what
                // keeps a frame Remix has not written out of the composite.
                renderPass.bindSampler("Sampler0",
                        new InteropGlTexture(texId, target.width, target.height));
                renderPass.setVertexBuffer(0, vertices);
                renderPass.setIndexBuffer(indexBuffer, indices.type());
                renderPass.drawIndexed(0, 6);
            }
        } finally {
            RenderSystem.getModelViewStack().popMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, savedProjectionType);
        }
    }
    
    /**
     * Cleans up resources.
     */
    public void shutdown() {
        LOGGER.info("TextureOverlay shutdown");
    }
}
