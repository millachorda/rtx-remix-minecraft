/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Asks for an OpenGL 4.6 core context instead of the 3.3 one Minecraft 26.3
 * requests.
 *
 * <p>The procedural sky generator needs OpenGL 4.4, and on NVIDIA drivers a 3.3
 * request yields exactly 3.3, where 1.21.1's GLFW request was promoted to the
 * driver's highest core version. When the driver cannot create a 4.6 context,
 * the original 3.3 attributes are restored and the context is created exactly
 * as vanilla would, so the game still starts on that hardware.
 *
 * <p>Once the device exists, its {@code GL_VENDOR}, {@code GL_RENDERER} and
 * {@code GL_VERSION} decide whether Remix may start on it; a context on a GPU
 * Remix does not support, or one without the GL extensions the GL/Vulkan interop
 * calls, disables Remix for the session (see {@link RemixSupport}).
 * This mixin applies only when the pre-launch check did not already disable Remix.
 */
@Mixin(targets = "com.mojang.renderpearl.backend.opengl.GlDevice")
public class GlContextVersionMixin {
    private static final int rtxremix$SDL_GL_CONTEXT_MAJOR_VERSION = 17;
    private static final int rtxremix$SDL_GL_CONTEXT_MINOR_VERSION = 18;

    @WrapOperation(
            method = "<init>",
            at = @At(value = "INVOKE",
                    target = "Lorg/lwjgl/sdl/SDLVideo;SDL_GL_CreateContext(J)J",
                    remap = false))
    private long rtxremix$createGl46Context(long window, Operation<Long> original) {
        SDLVideo.SDL_GL_SetAttribute(rtxremix$SDL_GL_CONTEXT_MAJOR_VERSION, 4);
        SDLVideo.SDL_GL_SetAttribute(rtxremix$SDL_GL_CONTEXT_MINOR_VERSION, 6);
        long context = original.call(window);
        if (context != 0L) {
            return context;
        }
        SDLVideo.SDL_GL_SetAttribute(rtxremix$SDL_GL_CONTEXT_MAJOR_VERSION, 3);
        SDLVideo.SDL_GL_SetAttribute(rtxremix$SDL_GL_CONTEXT_MINOR_VERSION, 3);
        return original.call(window);
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void rtxremix$checkContextGpu(CallbackInfo ci) {
        GLCapabilities capabilities = GL.getCapabilities();
        List<String> interopExtensions = new ArrayList<>();
        if (capabilities.GL_EXT_memory_object) interopExtensions.add("GL_EXT_memory_object");
        if (capabilities.GL_EXT_memory_object_win32) interopExtensions.add("GL_EXT_memory_object_win32");
        if (capabilities.GL_EXT_semaphore) interopExtensions.add("GL_EXT_semaphore");
        if (capabilities.GL_EXT_semaphore_win32) interopExtensions.add("GL_EXT_semaphore_win32");
        if (capabilities.GL_NV_timeline_semaphore) interopExtensions.add("GL_NV_timeline_semaphore");
        RemixSupport.onGlContextCreated(
                GL11C.glGetString(GL11C.GL_VENDOR),
                GL11C.glGetString(GL11C.GL_RENDERER),
                GL11C.glGetString(GL11C.GL_VERSION),
                interopExtensions);
    }
}
