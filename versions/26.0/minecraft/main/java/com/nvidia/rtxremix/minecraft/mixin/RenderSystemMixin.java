/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.mojang.renderpearl.backend.opengl.GlSurface;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Redirects the buffer swap inside the OpenGL backend's window surface
 * {@code present} to Remix's present, so Vulkan owns the swapchain whenever the
 * renderer is initialized. Before that, and if initialization fails, the SDL
 * swap runs unchanged.
 *
 * <p>{@code GlSurface.present} is the OpenGL backend's only swap of the game
 * window, and Minecraft reaches it once per rendered frame, after the main
 * render target holds the whole frame including the GUI.
 */
@Mixin(GlSurface.class)
public abstract class RenderSystemMixin {

    @Redirect(
        method = "present",
        at = @At(value = "INVOKE", target = "Lorg/lwjgl/sdl/SDLVideo;SDL_GL_SwapWindow(J)Z", remap = false),
        remap = false
    )
    private boolean rtxremix$redirectSwapBuffers(long window) {
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (renderer != null && renderer.isInitialized()) {
            renderer.presentHostFrame();
            return true;
        }
        return SDLVideo.SDL_GL_SwapWindow(window);
    }
}
