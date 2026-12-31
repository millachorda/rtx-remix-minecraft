/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Asks for an OpenGL 4.6 core context instead of the 3.3 one Minecraft requests.
 *
 * <p>The procedural sky generator needs OpenGL 4.4, and a driver may answer a 3.3
 * request with exactly 3.3. When the driver cannot create a 4.6 context, the original
 * 3.3 hints are restored and the window is created exactly as vanilla would, so the game
 * still starts on that hardware.
 */
@Mixin(Window.class)
public class WindowNeoForgeMixin {

    @WrapOperation(
            method = "<init>",
            at = @At(value = "INVOKE",
                    target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",
                    remap = false))
    private long rtxremix$createGl46Window(
            int width, int height, CharSequence title, long monitor, long share, Operation<Long> original) {
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 6);
        // Vanilla's boot error callback aborts the game on any GLFW error, which a
        // refused 4.6 request is; only the 3.2 attempt below may report one.
        GLFWErrorCallback bootCallback = GLFW.glfwSetErrorCallback(null);
        long window;
        try {
            window = original.call(width, height, title, monitor, share);
        } finally {
            GLFW.glfwSetErrorCallback(bootCallback);
        }
        if (window != 0L) {
            return window;
        }
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
        return original.call(width, height, title, monitor, share);
    }
}
