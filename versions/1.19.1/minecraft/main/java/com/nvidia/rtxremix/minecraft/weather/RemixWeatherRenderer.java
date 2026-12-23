/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.weather;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlSampler;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.backend.opengl.GlTextureView;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.nvidia.rtxremix.minecraft.MinecraftPlatform;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.ARBClipControl;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GL33;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Draws rain and snow with GL directly onto the composited Remix colour image,
 * depth-testing against the interop depth texture so weather is occluded by
 * path-traced geometry.
 *
 * <p>Vanilla builds the weather columns into one particle-format vertex stream,
 * rain quads first and snow quads after them; {@code WeatherEffectRendererMixin}
 * hands that stream here and suppresses vanilla's draw. Rain is drawn with the
 * refraction shader, snow with a particle shader that applies the lightmap and
 * the current fog as vanilla's particle shader does.
 *
 * <p>Render thread only, and after Remix has presented its image into GL: the
 * renderer owns its GL programs, buffers and framebuffer and reads the interop
 * textures the frame just produced. The graphics backend caches some GL state,
 * so every binding and capability changed here is read first and restored
 * exactly, and only indexed blend and colour-mask state for draw buffer 0 is
 * touched.
 */
public final class RemixWeatherRenderer {
    private static final float NEAR_PLANE = 0.05f;
    private static final float FAR_PLANE = 1000.0f;
    private static final Identifier RAIN_TEXTURE =
            Identifier.withDefaultNamespace("textures/environment/rain.png");
    private static final Identifier SNOW_TEXTURE =
            Identifier.withDefaultNamespace("textures/environment/snow.png");
    private static final String RAIN_SHADER_PATH =
            "/assets/" + MinecraftPlatform.RESOURCE_NAMESPACE + "/shaders/core/rain_refraction";
    private static final VertexFormat VERTEX_FORMAT = DefaultVertexFormat.PARTICLE;

    private static final int ATTRIBUTE_POSITION = 0;
    private static final int ATTRIBUTE_UV0 = 1;
    private static final int ATTRIBUTE_COLOR = 2;
    private static final int ATTRIBUTE_UV2 = 3;
    private static final int UNIT_WEATHER_TEXTURE = 0;
    private static final int UNIT_FINAL_COLOR = 1;
    private static final int UNIT_LIGHTMAP = 2;
    private static final int[] TEXTURE_UNITS =
            {UNIT_WEATHER_TEXTURE, UNIT_FINAL_COLOR, UNIT_LIGHTMAP};
    /** A binding point the backend leaves alone between passes; it is restored afterwards anyway. */
    private static final int FOG_UNIFORM_BINDING = 15;
    private static final int FOG_BLOCK_BYTES = 48;

    private static final String SNOW_VERTEX_SHADER = """
            #version 150
            in vec3 Position;
            in vec2 UV0;
            in vec4 Color;
            in ivec2 UV2;

            uniform mat4 ModelViewMat;
            uniform mat4 ProjMat;
            uniform sampler2D Sampler2;

            out float sphericalVertexDistance;
            out float cylindricalVertexDistance;
            out vec2 texCoord0;
            out vec4 vertexColor;

            void main() {
                gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
                // Positions are camera relative, so their length is the fog distance.
                sphericalVertexDistance = length(Position);
                cylindricalVertexDistance = max(length(Position.xz), abs(Position.y));
                texCoord0 = UV0;
                vec2 lightUv = clamp(
                    vec2(UV2) / 256.0 + 0.5 / 16.0,
                    vec2(0.5 / 16.0),
                    vec2(15.5 / 16.0));
                vertexColor = Color * texture(Sampler2, lightUv);
            }
            """;

    private static final String SNOW_FRAGMENT_SHADER = """
            #version 150
            uniform sampler2D Sampler0;
            uniform vec4 ColorModulator;

            layout(std140) uniform Fog {
                vec4 FogColor;
                float FogEnvironmentalStart;
                float FogEnvironmentalEnd;
                float FogRenderDistanceStart;
                float FogRenderDistanceEnd;
                float FogSkyEnd;
                float FogCloudsEnd;
            };

            in float sphericalVertexDistance;
            in float cylindricalVertexDistance;
            in vec2 texCoord0;
            in vec4 vertexColor;

            out vec4 fragColor;

            float fogRamp(float distance, float start, float end) {
                if (distance <= start) {
                    return 0.0;
                }
                if (distance >= end) {
                    return 1.0;
                }
                return (distance - start) / (end - start);
            }

            void main() {
                vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
                if (color.a < 0.1) {
                    discard;
                }
                float fog = max(
                    fogRamp(sphericalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd),
                    fogRamp(cylindricalVertexDistance, FogRenderDistanceStart, FogRenderDistanceEnd));
                fragColor = vec4(mix(color.rgb, FogColor.rgb, fog * FogColor.a), color.a);
            }
            """;

    private Matrix4f projection;
    private Matrix4f modelView;
    private GpuTextureView lightmap;
    private DepthSeeder depthSeeder;

    private ByteBuffer capturedVertices;
    private int capturedRainQuads;
    private int capturedSnowQuads;
    private boolean captured;
    private boolean committed;
    private int lastDrawCount;
    private int lastQuadCount;

    private WeatherProgram rainProgram;
    private WeatherProgram snowProgram;
    private int vertexArray;
    private int vertexBuffer;
    private int indexBuffer;
    private int indexQuadCapacity;
    private int framebuffer;
    private int depthRenderbuffer;
    private int depthWidth;
    private int depthHeight;
    private int fallbackFogBuffer;

    /**
     * Starts a frame's weather capture, dropping anything captured for a frame
     * that was never drawn.
     *
     * @param lightmapTexture the world lightmap the frame's weather is lit by
     */
    public void beginCaptureFrame(GpuTextureView lightmapTexture) {
        clearCapture();
        lightmap = lightmapTexture;
        lastDrawCount = 0;
        lastQuadCount = 0;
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

    /**
     * Keeps a copy of vanilla's weather vertex stream for this frame.
     *
     * @param vertices camera-relative quads, rain first, read from the buffer's
     *     position to its limit and left untouched
     * @param format the stream's vertex format, which must be the particle format
     * @param rainQuads number of leading rain quads
     * @param snowQuads number of snow quads after them
     */
    public void capture(ByteBuffer vertices, VertexFormat format, int rainQuads, int snowQuads) {
        if (!VERTEX_FORMAT.equals(format)) {
            throw new IllegalStateException("Weather vertices are not in the particle format: " + format);
        }
        int bytes = vertices.remaining();
        int expectedBytes = (rainQuads + snowQuads) * 4 * VERTEX_FORMAT.getVertexSize();
        if (bytes != expectedBytes) {
            throw new IllegalStateException("Weather stream holds " + bytes
                    + " bytes, expected " + expectedBytes);
        }
        if (capturedVertices == null || capturedVertices.capacity() < bytes) {
            if (capturedVertices != null) {
                MemoryUtil.memFree(capturedVertices);
            }
            capturedVertices = MemoryUtil.memAlloc(Math.max(bytes, 1));
        }
        capturedVertices.clear();
        capturedVertices.put(vertices.duplicate());
        capturedVertices.flip();
        capturedRainQuads = rainQuads;
        capturedSnowQuads = snowQuads;
        captured = true;
        committed = false;
    }

    /**
     * Drops this frame's capture because a loader's custom weather renderer drew the
     * weather instead of vanilla, so there is nothing for Remix to replace. That
     * renderer draws into vanilla's frame under the Remix image, so such a dimension
     * shows no weather while Remix renders the world.
     */
    public void discardCapturedFrame() {
        clearCapture();
    }

    /** Records that vanilla reached its weather draw this frame, which the capture replaces. */
    public void commitCapturedFrame() {
        if (captured) {
            committed = true;
        }
    }

    public void render(int finalColorTexture, int depthTexture) {
        if (!committed || capturedRainQuads + capturedSnowQuads == 0) {
            clearCapture();
            return;
        }
        if (depthTexture == 0) {
            clearCapture();
            throw new IllegalStateException("Remix depth texture is unavailable");
        }
        if (finalColorTexture == 0) {
            clearCapture();
            throw new IllegalStateException("Remix final-color texture is unavailable");
        }
        if (projection == null || modelView == null || lightmap == null) {
            clearCapture();
            throw new IllegalStateException("Weather camera state was not initialized");
        }

        try {
            Minecraft client = Minecraft.getInstance();
            RenderTarget target = client.gameRenderer.mainRenderTarget();
            int colorTexture = glTextureId(target.getColorTexture(), "main colour");
            ensureResources();
            renderDeferredDraws(client, target, colorTexture, finalColorTexture, depthTexture);
            lastDrawCount = (capturedRainQuads > 0 ? 1 : 0) + (capturedSnowQuads > 0 ? 1 : 0);
            lastQuadCount = capturedRainQuads + capturedSnowQuads;
        } finally {
            clearCapture();
        }
    }

    private void renderDeferredDraws(
            Minecraft client,
            RenderTarget target,
            int colorTexture,
            int finalColorTexture,
            int depthTexture) {
        int width = target.width;
        int height = target.height;
        int previousDrawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int previousReadFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousRenderbuffer = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int previousVertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int previousArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int previousUniformBuffer = GL11.glGetInteger(GL31.GL_UNIFORM_BUFFER_BINDING);
        int previousFogBuffer = GL30.glGetIntegeri(GL31.GL_UNIFORM_BUFFER_BINDING, FOG_UNIFORM_BINDING);
        long previousFogStart = GL32.glGetInteger64i(GL31.GL_UNIFORM_BUFFER_START, FOG_UNIFORM_BINDING);
        long previousFogSize = GL32.glGetInteger64i(GL31.GL_UNIFORM_BUFFER_SIZE, FOG_UNIFORM_BINDING);
        int previousActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int[] previousTextures = new int[TEXTURE_UNITS.length];
        int[] previousSamplers = new int[TEXTURE_UNITS.length];
        for (int i = 0; i < TEXTURE_UNITS.length; i++) {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + TEXTURE_UNITS[i]);
            previousTextures[i] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
            previousSamplers[i] = GL11.glGetInteger(GL33.GL_SAMPLER_BINDING);
        }
        int[] viewport = readIntegers(GL11.GL_VIEWPORT);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean blend = GL30.glIsEnabledi(GL11.GL_BLEND, 0);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        int[] scissorBox = readIntegers(GL11.GL_SCISSOR_BOX);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        int blendSourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int blendDestinationRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int blendSourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int blendDestinationAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        int blendEquationRgb = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_RGB);
        int blendEquationAlpha = GL11.glGetInteger(GL20.GL_BLEND_EQUATION_ALPHA);
        boolean[] colorMask = readColorMask();
        boolean clipControl = GL.getCapabilities().GL_ARB_clip_control;
        int clipOrigin = clipControl ? GL11.glGetInteger(ARBClipControl.GL_CLIP_ORIGIN) : 0;
        int clipDepthMode = clipControl ? GL11.glGetInteger(ARBClipControl.GL_CLIP_DEPTH_MODE) : 0;

        try {
            // The backend runs reversed depth with a zero-to-one clip range;
            // the weather projection and the Remix depth it is tested against
            // use the conventional range.
            if (clipControl) {
                ARBClipControl.glClipControl(
                        ARBClipControl.GL_LOWER_LEFT,
                        ARBClipControl.GL_NEGATIVE_ONE_TO_ONE);
            }
            bindFramebuffer(colorTexture, width, height);
            GL11.glViewport(0, 0, width, height);
            depthSeeder.seed(depthTexture, width, height);

            GL30.glEnablei(GL11.GL_BLEND, 0);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glDepthMask(false);
            GL30.glColorMaski(0, true, true, true, true);
            GL14.glBlendFuncSeparate(
                    GL11.GL_SRC_ALPHA,
                    GL11.GL_ONE_MINUS_SRC_ALPHA,
                    GL11.GL_ONE,
                    GL11.GL_ZERO);
            GL20.glBlendEquationSeparate(GL14.GL_FUNC_ADD, GL14.GL_FUNC_ADD);

            uploadVertices();
            GL30.glBindVertexArray(vertexArray);
            if (capturedRainQuads > 0) {
                renderRain(client, finalColorTexture);
            }
            if (capturedSnowQuads > 0) {
                renderSnow(client);
            }
        } finally {
            if (clipControl) {
                ARBClipControl.glClipControl(clipOrigin, clipDepthMode);
            }
            for (int i = 0; i < TEXTURE_UNITS.length; i++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + TEXTURE_UNITS[i]);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTextures[i]);
                GL33.glBindSampler(TEXTURE_UNITS[i], previousSamplers[i]);
            }
            GL13.glActiveTexture(previousActiveTexture);
            restoreUniformBinding(previousFogBuffer, previousFogStart, previousFogSize);
            GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, previousUniformBuffer);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousArrayBuffer);
            GL30.glBindVertexArray(previousVertexArray);
            GL20.glUseProgram(previousProgram);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, previousRenderbuffer);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDrawFramebuffer);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousReadFramebuffer);
            GL11.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            restoreCapability(GL11.GL_DEPTH_TEST, depthTest);
            if (blend) GL30.glEnablei(GL11.GL_BLEND, 0);
            else GL30.glDisablei(GL11.GL_BLEND, 0);
            restoreCapability(GL11.GL_CULL_FACE, cull);
            restoreCapability(GL11.GL_SCISSOR_TEST, scissor);
            GL11.glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
            GL11.glDepthFunc(depthFunction);
            GL11.glDepthMask(depthMask);
            GL30.glColorMaski(0, colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
            GL14.glBlendFuncSeparate(
                    blendSourceRgb,
                    blendDestinationRgb,
                    blendSourceAlpha,
                    blendDestinationAlpha);
            GL20.glBlendEquationSeparate(blendEquationRgb, blendEquationAlpha);
        }
    }

    private void renderRain(Minecraft client, int finalColorTexture) {
        WeatherProgram program = rainProgram;
        GL20.glUseProgram(program.id);
        program.setCommonUniforms(projection, modelView);
        bindWeatherTexture(client, RAIN_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + UNIT_FINAL_COLOR);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, finalColorTexture);
        GL33.glBindSampler(UNIT_FINAL_COLOR, 0);
        drawQuads(0, capturedRainQuads);
    }

    private void renderSnow(Minecraft client) {
        WeatherProgram program = snowProgram;
        GL20.glUseProgram(program.id);
        program.setCommonUniforms(projection, modelView);
        bindWeatherTexture(client, SNOW_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + UNIT_LIGHTMAP);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTextureId(lightmap, "lightmap"));
        GpuSampler lightmapSampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GL33.glBindSampler(UNIT_LIGHTMAP, glSamplerId(lightmapSampler));
        bindFog();
        drawQuads(capturedRainQuads, capturedSnowQuads);
    }

    private static void bindWeatherTexture(Minecraft client, Identifier id) {
        AbstractTexture texture = client.getTextureManager().getTexture(id);
        GL13.glActiveTexture(GL13.GL_TEXTURE0 + UNIT_WEATHER_TEXTURE);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, glTextureId(texture.getTexture(), id.toString()));
        GL33.glBindSampler(UNIT_WEATHER_TEXTURE, glSamplerId(texture.getSampler()));
    }

    /**
     * Binds the fog vanilla's shaders currently read. Without one the fallback
     * block has a transparent fog colour, which leaves colours untouched.
     */
    private void bindFog() {
        GpuBufferSlice fog = RenderSystem.getShaderFog();
        if (fog != null && fog.buffer() instanceof GlBuffer buffer) {
            GL30.glBindBufferRange(
                    GL31.GL_UNIFORM_BUFFER,
                    FOG_UNIFORM_BINDING,
                    buffer.handle(),
                    fog.offset(),
                    fog.length());
        } else {
            GL30.glBindBufferBase(GL31.GL_UNIFORM_BUFFER, FOG_UNIFORM_BINDING, fallbackFogBuffer);
        }
    }

    private static void drawQuads(int firstQuad, int quadCount) {
        GL11.glDrawElements(
                GL11.GL_TRIANGLES,
                quadCount * 6,
                GL11.GL_UNSIGNED_INT,
                (long) firstQuad * 6 * Integer.BYTES);
    }

    private void uploadVertices() {
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexBuffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, capturedVertices, GL15.GL_STREAM_DRAW);
        int quads = capturedRainQuads + capturedSnowQuads;
        if (quads > indexQuadCapacity) {
            int capacity = Math.max(quads, indexQuadCapacity * 2);
            IntBuffer indices = MemoryUtil.memAllocInt(capacity * 6);
            try {
                for (int quad = 0; quad < capacity; quad++) {
                    int base = quad * 4;
                    indices.put(base).put(base + 1).put(base + 2)
                            .put(base + 2).put(base + 3).put(base);
                }
                indices.flip();
                GL30.glBindVertexArray(vertexArray);
                GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
                GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices, GL15.GL_STATIC_DRAW);
            } finally {
                MemoryUtil.memFree(indices);
            }
            indexQuadCapacity = capacity;
        }
    }

    private void bindFramebuffer(int colorTexture, int width, int height) {
        if (depthWidth != width || depthHeight != height) {
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, depthRenderbuffer);
            GL30.glRenderbufferStorage(
                    GL30.GL_RENDERBUFFER, GL30.GL_DEPTH_COMPONENT32F, width, height);
            depthWidth = width;
            depthHeight = height;
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        // Reattached every frame: the main target's texture changes on resize.
        GL30.glFramebufferTexture2D(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_COLOR_ATTACHMENT0,
                GL11.GL_TEXTURE_2D,
                colorTexture,
                0);
        GL30.glFramebufferRenderbuffer(
                GL30.GL_FRAMEBUFFER,
                GL30.GL_DEPTH_ATTACHMENT,
                GL30.GL_RENDERBUFFER,
                depthRenderbuffer);
        GL20.glDrawBuffers(GL30.GL_COLOR_ATTACHMENT0);
        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Weather framebuffer is incomplete: 0x"
                    + Integer.toHexString(status));
        }
    }

    private void ensureResources() {
        if (depthSeeder == null) {
            depthSeeder = new DepthSeeder();
        }
        if (rainProgram == null) {
            rainProgram = new WeatherProgram(
                    loadShaderResource(RAIN_SHADER_PATH + ".vsh"),
                    loadShaderResource(RAIN_SHADER_PATH + ".fsh"),
                    "rain refraction");
        }
        if (snowProgram == null) {
            snowProgram = new WeatherProgram(SNOW_VERTEX_SHADER, SNOW_FRAGMENT_SHADER, "snow");
        }
        if (vertexArray != 0) {
            return;
        }

        int previousVertexArray = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int previousArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int previousUniformBuffer = GL11.glGetInteger(GL31.GL_UNIFORM_BUFFER_BINDING);
        try {
            vertexBuffer = GL15.glGenBuffers();
            indexBuffer = GL15.glGenBuffers();
            vertexArray = GL30.glGenVertexArrays();
            GL30.glBindVertexArray(vertexArray);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vertexBuffer);
            GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, indexBuffer);
            int stride = VERTEX_FORMAT.getVertexSize();
            GL20.glEnableVertexAttribArray(ATTRIBUTE_POSITION);
            GL20.glVertexAttribPointer(ATTRIBUTE_POSITION, 3, GL11.GL_FLOAT, false,
                    stride, offset("Position"));
            GL20.glEnableVertexAttribArray(ATTRIBUTE_UV0);
            GL20.glVertexAttribPointer(ATTRIBUTE_UV0, 2, GL11.GL_FLOAT, false,
                    stride, offset("UV0"));
            GL20.glEnableVertexAttribArray(ATTRIBUTE_COLOR);
            GL20.glVertexAttribPointer(ATTRIBUTE_COLOR, 4, GL11.GL_UNSIGNED_BYTE, true,
                    stride, offset("Color"));
            GL20.glEnableVertexAttribArray(ATTRIBUTE_UV2);
            GL30.glVertexAttribIPointer(ATTRIBUTE_UV2, 2, GL11.GL_SHORT,
                    stride, offset("UV2"));

            framebuffer = GL30.glGenFramebuffers();
            depthRenderbuffer = GL30.glGenRenderbuffers();
            depthWidth = 0;
            depthHeight = 0;

            fallbackFogBuffer = GL15.glGenBuffers();
            GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, fallbackFogBuffer);
            GL15.glBufferData(GL31.GL_UNIFORM_BUFFER, FOG_BLOCK_BYTES, GL15.GL_STATIC_DRAW);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                GL15.glBufferSubData(GL31.GL_UNIFORM_BUFFER, 0, stack.calloc(FOG_BLOCK_BYTES));
            }
        } finally {
            GL15.glBindBuffer(GL31.GL_UNIFORM_BUFFER, previousUniformBuffer);
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, previousArrayBuffer);
            GL30.glBindVertexArray(previousVertexArray);
        }
    }

    private static long offset(String attribute) {
        VertexFormatElement element = VERTEX_FORMAT.getElement(attribute);
        if (element == null) {
            throw new IllegalStateException("Particle vertex format has no " + attribute);
        }
        return element.offset();
    }

    private static void restoreUniformBinding(int buffer, long start, long size) {
        if (buffer == 0 || size == 0L) {
            GL30.glBindBufferBase(GL31.GL_UNIFORM_BUFFER, FOG_UNIFORM_BINDING, buffer);
        } else {
            GL30.glBindBufferRange(GL31.GL_UNIFORM_BUFFER, FOG_UNIFORM_BINDING, buffer, start, size);
        }
    }

    private static int glTextureId(GpuTexture texture, String name) {
        if (texture instanceof GlTexture glTexture) {
            return glTexture.glId();
        }
        throw new IllegalStateException("Weather needs the OpenGL " + name + " texture, got " + texture);
    }

    private static int glTextureId(GpuTextureView view, String name) {
        if (view instanceof GlTextureView glView) {
            return glView.texture().glId();
        }
        throw new IllegalStateException("Weather needs the OpenGL " + name + " texture, got " + view);
    }

    private static int glSamplerId(GpuSampler sampler) {
        if (sampler instanceof GlSampler glSampler) {
            return glSampler.getId();
        }
        throw new IllegalStateException("Weather needs an OpenGL sampler, got " + sampler);
    }

    private static String loadShaderResource(String path) {
        try (InputStream stream = RemixWeatherRenderer.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing weather shader " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read weather shader " + path, exception);
        }
    }

    private static void restoreCapability(int capability, boolean enabled) {
        if (enabled) GL11.glEnable(capability);
        else GL11.glDisable(capability);
    }

    private static int[] readIntegers(int parameter) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer values = stack.mallocInt(4);
            GL11.glGetIntegerv(parameter, values);
            return new int[]{values.get(0), values.get(1), values.get(2), values.get(3)};
        }
    }

    private static boolean[] readColorMask() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer values = stack.malloc(4);
            GL30.glGetBooleani_v(GL11.GL_COLOR_WRITEMASK, 0, values);
            return new boolean[]{
                    values.get(0) != 0,
                    values.get(1) != 0,
                    values.get(2) != 0,
                    values.get(3) != 0
            };
        }
    }

    private void clearCapture() {
        captured = false;
        committed = false;
        capturedRainQuads = 0;
        capturedSnowQuads = 0;
        if (capturedVertices != null) {
            capturedVertices.clear().limit(0);
        }
    }

    public int getLastDrawCount() {
        return lastDrawCount;
    }

    public int getLastQuadCount() {
        return lastQuadCount;
    }

    public void cleanup() {
        clearCapture();
        if (capturedVertices != null) {
            MemoryUtil.memFree(capturedVertices);
            capturedVertices = null;
        }
        if (depthSeeder != null) {
            depthSeeder.destroy();
            depthSeeder = null;
        }
        if (rainProgram != null) {
            rainProgram.destroy();
            rainProgram = null;
        }
        if (snowProgram != null) {
            snowProgram.destroy();
            snowProgram = null;
        }
        if (vertexArray != 0) {
            GL30.glDeleteVertexArrays(vertexArray);
            GL15.glDeleteBuffers(vertexBuffer);
            GL15.glDeleteBuffers(indexBuffer);
            GL15.glDeleteBuffers(fallbackFogBuffer);
            GL30.glDeleteFramebuffers(framebuffer);
            GL30.glDeleteRenderbuffers(depthRenderbuffer);
            vertexArray = 0;
            vertexBuffer = 0;
            indexBuffer = 0;
            fallbackFogBuffer = 0;
            framebuffer = 0;
            depthRenderbuffer = 0;
            indexQuadCapacity = 0;
            depthWidth = 0;
            depthHeight = 0;
        }
        lightmap = null;
    }

    /** A linked weather program and the uniforms the renderer sets on it. */
    private static final class WeatherProgram {
        private final int id;
        private final int modelViewLocation;
        private final int projectionLocation;
        private final int colorModulatorLocation;

        private WeatherProgram(String vertexSource, String fragmentSource, String name) {
            int vertexShader = compileShader(GL20.GL_VERTEX_SHADER, vertexSource, name);
            int fragmentShader = 0;
            int linkedProgram = 0;
            try {
                fragmentShader = compileShader(GL20.GL_FRAGMENT_SHADER, fragmentSource, name);
                linkedProgram = GL20.glCreateProgram();
                GL20.glAttachShader(linkedProgram, vertexShader);
                GL20.glAttachShader(linkedProgram, fragmentShader);
                GL20.glBindAttribLocation(linkedProgram, ATTRIBUTE_POSITION, "Position");
                GL20.glBindAttribLocation(linkedProgram, ATTRIBUTE_UV0, "UV0");
                GL20.glBindAttribLocation(linkedProgram, ATTRIBUTE_COLOR, "Color");
                GL20.glBindAttribLocation(linkedProgram, ATTRIBUTE_UV2, "UV2");
                GL30.glBindFragDataLocation(linkedProgram, 0, "fragColor");
                GL20.glLinkProgram(linkedProgram);
                if (GL20.glGetProgrami(linkedProgram, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                    String log = GL20.glGetProgramInfoLog(linkedProgram);
                    GL20.glDeleteProgram(linkedProgram);
                    linkedProgram = 0;
                    throw new IllegalStateException("Failed to link " + name + " shader: " + log);
                }
            } finally {
                GL20.glDeleteShader(vertexShader);
                if (fragmentShader != 0) {
                    GL20.glDeleteShader(fragmentShader);
                }
            }
            id = linkedProgram;
            modelViewLocation = GL20.glGetUniformLocation(id, "ModelViewMat");
            projectionLocation = GL20.glGetUniformLocation(id, "ProjMat");
            colorModulatorLocation = GL20.glGetUniformLocation(id, "ColorModulator");

            int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            try {
                GL20.glUseProgram(id);
                setSampler("Sampler0", UNIT_WEATHER_TEXTURE);
                setSampler("Sampler1", UNIT_FINAL_COLOR);
                setSampler("Sampler2", UNIT_LIGHTMAP);
                int fogBlock = GL31.glGetUniformBlockIndex(id, "Fog");
                if (fogBlock != GL31.GL_INVALID_INDEX) {
                    GL31.glUniformBlockBinding(id, fogBlock, FOG_UNIFORM_BINDING);
                }
            } finally {
                GL20.glUseProgram(previousProgram);
            }
        }

        private void setSampler(String uniform, int unit) {
            int location = GL20.glGetUniformLocation(id, uniform);
            if (location >= 0) {
                GL20.glUniform1i(location, unit);
            }
        }

        /** Sets the matrices and a white colour modulator on the bound program. */
        private void setCommonUniforms(Matrix4f projection, Matrix4f modelView) {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FloatBuffer matrix = stack.mallocFloat(16);
                if (projectionLocation >= 0) {
                    GL20.glUniformMatrix4fv(projectionLocation, false, projection.get(matrix));
                }
                if (modelViewLocation >= 0) {
                    GL20.glUniformMatrix4fv(modelViewLocation, false, modelView.get(matrix));
                }
            }
            if (colorModulatorLocation >= 0) {
                GL20.glUniform4f(colorModulatorLocation, 1.0f, 1.0f, 1.0f, 1.0f);
            }
        }

        private void destroy() {
            GL20.glDeleteProgram(id);
        }

        private static int compileShader(int type, String source, String name) {
            int shader = GL20.glCreateShader(type);
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
                String log = GL20.glGetShaderInfoLog(shader);
                GL20.glDeleteShader(shader);
                throw new IllegalStateException("Failed to compile " + name + " shader: " + log);
            }
            return shader;
        }
    }

    private static final class DepthSeeder {
        private static final String VERTEX_SHADER = """
                #version 150
                void main() {
                    vec2 position = vec2(
                        float((gl_VertexID << 1) & 2),
                        float(gl_VertexID & 2));
                    gl_Position = vec4(position * 2.0 - 1.0, 0.0, 1.0);
                }
                """;

        private static final String FRAGMENT_SHADER = """
                #version 150
                uniform sampler2D RemixDepth;
                uniform vec2 FramebufferSize;
                void main() {
                    vec2 uv = vec2(
                        gl_FragCoord.x / FramebufferSize.x,
                        1.0 - gl_FragCoord.y / FramebufferSize.y);
                    gl_FragDepth = texture(RemixDepth, uv).r;
                }
                """;

        private final int program;
        private final int vertexArray;
        private final int remixDepthLocation;
        private final int framebufferSizeLocation;

        private DepthSeeder() {
            int vertexShader = compileShader(GL20.GL_VERTEX_SHADER, VERTEX_SHADER);
            int fragmentShader = 0;
            int linkedProgram = 0;
            try {
                fragmentShader = compileShader(GL20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
                linkedProgram = GL20.glCreateProgram();
                GL20.glAttachShader(linkedProgram, vertexShader);
                GL20.glAttachShader(linkedProgram, fragmentShader);
                GL20.glLinkProgram(linkedProgram);
                if (GL20.glGetProgrami(linkedProgram, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
                    String log = GL20.glGetProgramInfoLog(linkedProgram);
                    GL20.glDeleteProgram(linkedProgram);
                    linkedProgram = 0;
                    throw new IllegalStateException("Failed to link depth seeding shader: " + log);
                }
            } finally {
                GL20.glDeleteShader(vertexShader);
                if (fragmentShader != 0) {
                    GL20.glDeleteShader(fragmentShader);
                }
            }
            program = linkedProgram;
            remixDepthLocation = GL20.glGetUniformLocation(program, "RemixDepth");
            framebufferSizeLocation = GL20.glGetUniformLocation(program, "FramebufferSize");
            vertexArray = GL30.glGenVertexArrays();
        }

        /**
         * Writes the Remix depth into the bound framebuffer's depth. The caller
         * owns and restores the framebuffer, program, vertex array and texture
         * unit 0 bindings; this restores the state it changes beyond those.
         */
        private void seed(int depthTexture, int width, int height) {
            boolean previousDepthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            int previousDepthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
            boolean previousScissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            boolean previousBlend = GL30.glIsEnabledi(GL11.GL_BLEND, 0);
            boolean previousCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            boolean previousDepthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
            boolean[] previousColorMask = readColorMask();
            try {
                // OpenGL suppresses depth writes entirely when the depth test is disabled.
                GL11.glEnable(GL11.GL_DEPTH_TEST);
                GL11.glDepthFunc(GL11.GL_ALWAYS);
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL30.glDisablei(GL11.GL_BLEND, 0);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDepthMask(true);
                GL30.glColorMaski(0, false, false, false, false);
                GL20.glUseProgram(program);
                GL20.glUniform1i(remixDepthLocation, 0);
                GL20.glUniform2f(framebufferSizeLocation, width, height);
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
                // A sampler object left on the unit would override the depth
                // texture's own sampling state.
                GL33.glBindSampler(0, 0);
                GL30.glBindVertexArray(vertexArray);
                GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
            } finally {
                GL30.glColorMaski(
                        0,
                        previousColorMask[0],
                        previousColorMask[1],
                        previousColorMask[2],
                        previousColorMask[3]);
                GL11.glDepthMask(previousDepthMask);
                GL11.glDepthFunc(previousDepthFunction);
                restoreCapability(GL11.GL_DEPTH_TEST, previousDepthTest);
                restoreCapability(GL11.GL_SCISSOR_TEST, previousScissor);
                if (previousBlend) GL30.glEnablei(GL11.GL_BLEND, 0);
                else GL30.glDisablei(GL11.GL_BLEND, 0);
                restoreCapability(GL11.GL_CULL_FACE, previousCull);
            }
        }

        private void destroy() {
            GL30.glDeleteVertexArrays(vertexArray);
            GL20.glDeleteProgram(program);
        }

        private static int compileShader(int type, String source) {
            int shader = GL20.glCreateShader(type);
            GL20.glShaderSource(shader, source);
            GL20.glCompileShader(shader);
            if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
                String log = GL20.glGetShaderInfoLog(shader);
                GL20.glDeleteShader(shader);
                throw new IllegalStateException("Failed to compile depth seeding shader: " + log);
            }
            return shader;
        }
    }
}
