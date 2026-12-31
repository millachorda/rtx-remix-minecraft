/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.opengl.GlBackend;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.GpuBackend;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Asks for an OpenGL 4.6 core context instead of the 3.3 one Minecraft requests.
 *
 * <p>The procedural sky generator needs OpenGL 4.4, and a driver may answer a 3.3
 * request with exactly 3.3. When the driver cannot create a 4.6 context, the original
 * 3.3 hints are restored and the window is created exactly as vanilla would, so the game
 * still starts on that hardware. A window of another backend is left alone.
 */
@Mixin(Window.class)
public class WindowMixin {

    @WrapOperation(
            method = "createGlfwWindow",
            at = @At(value = "INVOKE",
                    target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",
                    remap = false))
    private static long rtxremix$createGl46Window(
            int width, int height, CharSequence title, long monitor, long share, Operation<Long> original,
            @Local(argsOnly = true) GpuBackend backend) {
        if (backend instanceof GlBackend) {
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 6);
            long window = original.call(width, height, title, monitor, share);
            if (window != 0L) {
                return window;
            }
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
        }
        return original.call(width, height, title, monitor, share);
    }
}
