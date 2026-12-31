/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.platform.Window;
import com.nvidia.rtxremix.minecraft.RemixSupport;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GLCapabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Once the window's OpenGL context exists, its {@code GL_VENDOR}, {@code GL_RENDERER} and
 * {@code GL_VERSION} decide whether Remix may start on it; a context on a GPU Remix does
 * not support, or one without the GL extensions the GL/Vulkan interop calls, disables
 * Remix for the session (see {@link RemixSupport}). This mixin applies only when the
 * pre-launch check did not already disable Remix.
 *
 * <p>The constructor makes the context current and creates its capabilities on every
 * loader, including where the loader's early display created the window.
 */
@Mixin(Window.class)
public abstract class GlContextCheckMixin {
    @Inject(method = "<init>", at = @At("TAIL"))
    private void rtxremix$checkContextGpu(CallbackInfo ci) {
        GLCapabilities capabilities = GL.getCapabilities();
        List<String> interopExtensions = new ArrayList<>();
        if (capabilities.GL_EXT_memory_object) interopExtensions.add("GL_EXT_memory_object");
        if (capabilities.GL_EXT_memory_object_win32) interopExtensions.add("GL_EXT_memory_object_win32");
        if (capabilities.GL_EXT_semaphore) interopExtensions.add("GL_EXT_semaphore");
        if (capabilities.GL_EXT_semaphore_win32) interopExtensions.add("GL_EXT_semaphore_win32");
        // This version's LWJGL has no capability flag for this one.
        for (int i = 0; i < GL11C.glGetInteger(GL30C.GL_NUM_EXTENSIONS); i++) {
            if ("GL_NV_timeline_semaphore".equals(GL30C.glGetStringi(GL11C.GL_EXTENSIONS, i))) {
                interopExtensions.add("GL_NV_timeline_semaphore");
            }
        }
        RemixSupport.onGlContextCreated(
                GL11C.glGetString(GL11C.GL_VENDOR),
                GL11C.glGetString(GL11C.GL_RENDERER),
                GL11C.glGetString(GL11C.GL_VERSION),
                interopExtensions);
    }
}
