/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Asks for an OpenGL 4.6 core context instead of the 3.2 one Minecraft requests.
 *
 * <p>The procedural sky generator needs OpenGL 4.4, and a driver may answer a 3.2
 * request with exactly 3.2. When the driver cannot create a 4.6 context, the original
 * 3.2 hints are restored and the window is created exactly as vanilla would, so the game
 * still starts on that hardware. Forge and NeoForge create the window themselves, in
 * their early loading screen, with the newest context the driver offers.
 */
@Mixin(Window.class)
public abstract class WindowFabricMixin {
    @WrapOperation(
            method = "<init>",
            at = @At(value = "INVOKE",
                    target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",
                    remap = false))
    private long rtxremix$createGl46Window(
            int width, int height, CharSequence title, long monitor, long share, Operation<Long> original) {
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 4);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 6);
        long window = original.call(width, height, title, monitor, share);
        if (window != 0L) {
            return window;
        }
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
        return original.call(width, height, title, monitor, share);
    }
}
