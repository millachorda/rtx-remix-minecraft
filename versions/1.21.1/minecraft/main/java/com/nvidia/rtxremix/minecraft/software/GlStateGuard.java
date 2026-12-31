/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.software;

import static org.lwjgl.opengl.GL33C.*;

import java.nio.ByteBuffer;
import org.lwjgl.system.MemoryStack;

/**
 * Puts back every piece of GL state the software renderer changes. Minecraft caches what it last
 * bound, so the real state must be exactly what it was, or later vanilla draws use the wrong thing.
 */
final class GlStateGuard implements AutoCloseable {
    /** Texture units the renderer binds, from unit 0. */
    static final int UNITS = 10;
    private static final int[] SWITCHES = {GL_BLEND, GL_DEPTH_TEST, GL_CULL_FACE, GL_SCISSOR_TEST,
        GL_STENCIL_TEST, GL_COLOR_LOGIC_OP, GL_SAMPLE_ALPHA_TO_COVERAGE, GL_RASTERIZER_DISCARD};
    private static final int[] UNPACK = {GL_UNPACK_ALIGNMENT, GL_UNPACK_ROW_LENGTH, GL_UNPACK_SKIP_ROWS,
        GL_UNPACK_SKIP_PIXELS, GL_UNPACK_IMAGE_HEIGHT, GL_UNPACK_SKIP_IMAGES};

    private final int program = glGetInteger(GL_CURRENT_PROGRAM);
    private final int vertexArray = glGetInteger(GL_VERTEX_ARRAY_BINDING);
    private final int drawFramebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
    private final int readFramebuffer = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
    private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
    private final int unpackBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
    private final int[] viewport = new int[4];
    private final int[] polygonMode = new int[2];
    private final int[] unpack = new int[UNPACK.length];
    private final int[] textures2d = new int[UNITS];
    private final int[] textures3d = new int[UNITS];
    private final int[] samplers = new int[UNITS];
    private final boolean[] switches = new boolean[SWITCHES.length];
    private final boolean[] colorMask = new boolean[4];
    private final boolean depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);

    GlStateGuard() {
        glGetIntegerv(GL_VIEWPORT, viewport);
        glGetIntegerv(GL_POLYGON_MODE, polygonMode);
        for (int i = 0; i < UNPACK.length; i++) {
            unpack[i] = glGetInteger(UNPACK[i]);
            glPixelStorei(UNPACK[i], i == 0 ? 1 : 0);
        }
        for (int i = 0; i < UNITS; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            textures2d[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
            textures3d[i] = glGetInteger(GL_TEXTURE_BINDING_3D);
            samplers[i] = glGetInteger(GL_SAMPLER_BINDING);
        }
        for (int i = 0; i < SWITCHES.length; i++) {
            switches[i] = glIsEnabled(SWITCHES[i]);
            glDisable(SWITCHES[i]);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer mask = stack.malloc(4);
            glGetBooleanv(GL_COLOR_WRITEMASK, mask);
            for (int i = 0; i < 4; i++) {
                colorMask[i] = mask.get(i) != 0;
            }
        }
        glColorMask(true, true, true, true);
        glDepthMask(false);
        glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
    }

    @Override
    public void close() {
        for (int i = 0; i < UNITS; i++) {
            glActiveTexture(GL_TEXTURE0 + i);
            glBindTexture(GL_TEXTURE_2D, textures2d[i]);
            glBindTexture(GL_TEXTURE_3D, textures3d[i]);
            glBindSampler(i, samplers[i]);
        }
        glActiveTexture(activeTexture);
        for (int i = 0; i < UNPACK.length; i++) {
            glPixelStorei(UNPACK[i], unpack[i]);
        }
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
        for (int i = 0; i < SWITCHES.length; i++) {
            if (switches[i]) {
                glEnable(SWITCHES[i]);
            } else {
                glDisable(SWITCHES[i]);
            }
        }
        glColorMask(colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
        glDepthMask(depthMask);
        glPolygonMode(GL_FRONT_AND_BACK, polygonMode[0]);
        glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        glBindVertexArray(vertexArray);
        glUseProgram(program);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFramebuffer);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, readFramebuffer);
    }
}
