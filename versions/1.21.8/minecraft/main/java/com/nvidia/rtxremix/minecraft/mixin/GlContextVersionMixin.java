/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.RemixSupport;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GLCapabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Checks the OpenGL context {@code WindowMixin} asked for.
 *
 * <p>Once the device exists, its {@code GL_VENDOR}, {@code GL_RENDERER} and
 * {@code GL_VERSION} decide whether Remix may start on it; a context on a GPU
 * Remix does not support, or one without the GL extensions the GL/Vulkan interop
 * calls, disables Remix for the session (see {@link RemixSupport}).
 * This mixin applies only when the pre-launch check did not already disable Remix.
 */
@Mixin(targets = "com.mojang.blaze3d.opengl.GlDevice")
public class GlContextVersionMixin {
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
