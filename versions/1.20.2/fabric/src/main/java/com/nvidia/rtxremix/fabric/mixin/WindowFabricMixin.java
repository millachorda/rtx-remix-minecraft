/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

/** Fabric's GL4.4 window creation mixin. */
@Mixin(value = com.mojang.blaze3d.platform.Window.class, remap = false)
public abstract class WindowFabricMixin {

    @Shadow
    private long window;

    @Inject(
        method = "<init>",
        at = @At(
            value = "INVOKE",
            target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J",
            remap = false
        )
    )
    private void rtxremix$requireOpenGl44(CallbackInfo ci) {
        // Core-profile 4.4: the GL interop imports Remix's images and semaphores
        // through EXT_memory_object and EXT_semaphore.
        // We can't directly set GLFW hints from here; this mixin is kept for
        // API parity with newer Fabric targets that handle context creation.
    }

    @Inject(method = "<init>", at = @At("TAIL"))
    private void rtxremix$onWindowCreated(CallbackInfo ci) {
        com.nvidia.rtxremix.minecraft.MinecraftRuntime.LOGGER.info(
            "Window created with GLFW handle: {}", window);
    }
}