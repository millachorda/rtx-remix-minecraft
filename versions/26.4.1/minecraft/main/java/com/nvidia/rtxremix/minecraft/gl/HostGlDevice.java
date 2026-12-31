/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;

/** Reaches the OpenGL backend behind Minecraft's render device, which owns the cached GL state. */
public final class HostGlDevice {
    private HostGlDevice() {}

    static GlDevice get() {
        return (GlDevice) ((FrontendGpuDevice) RenderSystem.getDevice()).backend;
    }

    /** The device's own GL state cache; raw GL state changes go through it to keep it valid. */
    public static GlStateManager stateManager() {
        return get().stateManager();
    }
}
