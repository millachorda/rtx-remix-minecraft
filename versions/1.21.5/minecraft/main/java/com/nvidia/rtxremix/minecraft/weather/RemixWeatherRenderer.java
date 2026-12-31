/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.weather;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import com.nvidia.rtxremix.minecraft.gl.InteropGlTexture;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;

import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Draws rain and snow with GL directly onto the composited Remix colour image,
 * depth-testing against the interop depth texture so weather is occluded by
 * path-traced geometry.
 *
 * <p>Render thread only, and after Remix has presented its image into GL: the
 * renderer owns its GL buffers and reads the interop textures the frame just
 * produced.
 */
public final class RemixWeatherRenderer {
    private static final float NEAR_PLANE = 0.05f;
    private static final float FAR_PLANE = 1000.0f;
    private static final ResourceLocation RAIN_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/environment/rain.png");
    private static final ResourceLocation SNOW_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/environment/snow.png");
    private static final BlendFunction BLEND = new BlendFunction(
            SourceFactor.SRC_ALPHA, DestFactor.ONE_MINUS_SRC_ALPHA,
            SourceFactor.ONE, DestFactor.ZERO);

    /** Writes the Remix depth, flipped to GL's orientation, over a cleared depth buffer. */
    private static final RenderPipeline DEPTH_SEED = RenderPipeline.builder()
            .withLocation(id("pipeline/remix_depth_seed"))
            .withVertexShader("core/blit_screen")
            .withFragmentShader(id("core/depth_seed"))
            .withSampler("RemixDepth")
            .withColorWrite(false)
            .withCull(false)
            .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS)
            .build();

    private static final RenderPipeline RAIN = RenderPipeline.builder()
            .withLocation(id("pipeline/rain_refraction"))
            .withVertexShader(id("core/rain_refraction"))
            .withFragmentShader(id("core/rain_refraction"))
            .withSampler("Sampler0")
            .withSampler("Sampler1")
            .withUniform("ModelViewMat", UniformType.MATRIX4X4)
            .withUniform("ProjMat", UniformType.MATRIX4X4)
            .withUniform("ColorModulator", UniformType.VEC4)
            .withBlend(BLEND)
            .withDepthWrite(false)
            .withCull(false)
            .withVertexFormat(DefaultVertexFormat.PARTICLE, VertexFormat.Mode.QUADS)
            .build();

    private static final RenderPipeline SNOW = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
            .withLocation(id("pipeline/snow"))
            .withBlend(BLEND)
            .withDepthWrite(false)
            .withCull(false)
            .build();

    private final CapturedLayer rain = new CapturedLayer();
    private final CapturedLayer snow = new CapturedLayer();
    private Matrix4f projection;
    private Matrix4f modelView;
    private LightTexture lightmap;
    private int lastDrawCount;
    private int lastQuadCount;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MinecraftPlatform.RESOURCE_NAMESPACE, path);
    }

    /**
     * Starts a frame's weather capture and returns the buffer source vanilla must draw its
     * weather into. Rain and snow go to the capture; any other layer goes to
     * {@code vanilla}. {@link #endCaptureFrame} must follow the draw.
     */
    public MultiBufferSource beginCaptureFrame(LightTexture lightmapTextureManager, MultiBufferSource vanilla) {
        closePendingDraws();
        lightmap = lightmapTextureManager;
        lastDrawCount = 0;
        lastQuadCount = 0;
        boolean shaderTransparency = Minecraft.useShaderTransparency();
        RenderType rainLayer = RenderType.weather(RAIN_TEXTURE, shaderTransparency);
        RenderType snowLayer = RenderType.weather(SNOW_TEXTURE, shaderTransparency);
        return layer -> {
            if (layer == rainLayer) {
                return rain.begin();
            }
            return layer == snowLayer ? snow.begin() : vanilla.getBuffer(layer);
        };
    }

    /** Finishes the vertices captured since {@link #beginCaptureFrame}. */
    public void endCaptureFrame() {
        rain.end();
        snow.end();
    }

    public void updateCamera(Camera camera, float fovYDegrees, float aspect) {
        Quaternionf cameraRotation = camera.rotation().conjugate(new Quaternionf());
        modelView = new Matrix4f().rotation(cameraRotation);
        projection = new Matrix4f().perspective(
                (float) Math.toRadians(fovYDegrees),
                aspect,
                NEAR_PLANE,
                FAR_PLANE);
    }

    public void render(int finalColorTexture, int depthTexture) {
        if (rain.mesh == null && snow.mesh == null) {
            return;
        }
        try {
            if (depthTexture == 0) {
                throw new IllegalStateException("Remix depth texture is unavailable");
            }
            if (finalColorTexture == 0) {
                throw new IllegalStateException("Remix final-color texture is unavailable");
            }
            if (projection == null || modelView == null || lightmap == null) {
                throw new IllegalStateException("Weather camera state was not initialized");
            }
            lastDrawCount = (rain.mesh == null ? 0 : 1) + (snow.mesh == null ? 0 : 1);
            lastQuadCount = rain.quadCount() + snow.quadCount();
            RenderTarget target = Minecraft.getInstance().getMainRenderTarget();
            seedDepth(target, depthTexture);
            renderDeferredDraws(target, finalColorTexture);
        } finally {
            closePendingDraws();
        }
    }

    private static void seedDepth(RenderTarget target, int depthTexture) {
        RenderSystem.AutoStorageIndexBuffer indices =
                RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBuffer indexBuffer = indices.getBuffer(6);
        // The depth test must stay on for depth to be written, and passes everywhere
        // against the cleared far plane.
        try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                target.getColorTexture(), OptionalInt.empty(),
                target.getDepthTexture(), OptionalDouble.of(1.0))) {
            renderPass.setPipeline(DEPTH_SEED);
            renderPass.bindSampler("RemixDepth",
                    new InteropGlTexture(depthTexture, target.width, target.height));
            renderPass.setVertexBuffer(0, RenderSystem.getQuadVertexBuffer());
            renderPass.setIndexBuffer(indexBuffer, indices.type());
            renderPass.drawIndexed(0, 6);
        }
    }

    private void renderDeferredDraws(RenderTarget target, int finalColorTexture) {
        Matrix4f savedProjection = RenderSystem.getProjectionMatrix();
        ProjectionType savedProjectionType = RenderSystem.getProjectionType();
        Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
        float[] shaderColor = RenderSystem.getShaderColor().clone();

        RenderSystem.setProjectionMatrix(projection, ProjectionType.ORTHOGRAPHIC);
        modelViewStack.pushMatrix();
        modelViewStack.set(modelView);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        lightmap.turnOnLightLayer();
        try {
            if (rain.mesh != null) {
                draw(target, RAIN, rain.mesh, RAIN_TEXTURE, "Sampler1",
                        new InteropGlTexture(finalColorTexture, target.width, target.height));
            }
            if (snow.mesh != null) {
                draw(target, SNOW, snow.mesh, SNOW_TEXTURE, "Sampler2",
                        RenderSystem.getShaderTexture(2));
            }
        } finally {
            lightmap.turnOffLightLayer();
            modelViewStack.popMatrix();
            RenderSystem.setProjectionMatrix(savedProjection, savedProjectionType);
            RenderSystem.setShaderColor(
                    shaderColor[0], shaderColor[1], shaderColor[2], shaderColor[3]);
        }
    }

    private static void draw(
            RenderTarget target, RenderPipeline pipeline, MeshData mesh, ResourceLocation texture,
            String secondSampler, GpuTexture secondTexture) {
        GpuTexture weatherTexture =
                Minecraft.getInstance().getTextureManager().getTexture(texture).getTexture();
        GpuBuffer vertices = pipeline.getVertexFormat().uploadImmediateVertexBuffer(mesh.vertexBuffer());
        int indexCount = mesh.drawState().indexCount();
        RenderSystem.AutoStorageIndexBuffer indices =
                RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        GpuBuffer indexBuffer = indices.getBuffer(indexCount);
        try (RenderPass renderPass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                target.getColorTexture(), OptionalInt.empty(),
                target.getDepthTexture(), OptionalDouble.empty())) {
            renderPass.setPipeline(pipeline);
            renderPass.bindSampler("Sampler0", weatherTexture);
            renderPass.bindSampler(secondSampler, secondTexture);
            renderPass.setVertexBuffer(0, vertices);
            renderPass.setIndexBuffer(indexBuffer, indices.type());
            renderPass.drawIndexed(0, indexCount);
        }
    }

    private void closePendingDraws() {
        rain.discard();
        snow.discard();
    }

    public int getLastDrawCount() {
        return lastDrawCount;
    }

    public int getLastQuadCount() {
        return lastQuadCount;
    }

    public void cleanup() {
        rain.destroy();
        snow.destroy();
    }

    /** One weather texture's vertices for the frame, on storage kept across frames. */
    private static final class CapturedLayer {
        private ByteBufferBuilder storage;
        private BufferBuilder builder;
        private MeshData mesh;

        private VertexConsumer begin() {
            if (builder == null) {
                if (storage == null) {
                    storage = new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE);
                }
                builder = new BufferBuilder(
                        storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.PARTICLE);
            }
            return builder;
        }

        private void end() {
            if (builder != null) {
                mesh = builder.build();
                builder = null;
            }
        }

        private int quadCount() {
            return mesh == null ? 0 : mesh.drawState().vertexCount() / 4;
        }

        private void discard() {
            end();
            if (mesh != null) {
                mesh.close();
                mesh = null;
            }
        }

        private void destroy() {
            discard();
            if (storage != null) {
                storage.close();
                storage = null;
            }
        }
    }
}
