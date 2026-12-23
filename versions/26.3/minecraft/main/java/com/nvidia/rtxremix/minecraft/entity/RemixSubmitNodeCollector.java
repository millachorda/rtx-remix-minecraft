/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.entity;

/**
 * Stub {@link SubmitNodeCollector} for NeoForge 21.1.265 / MC 26.3.
 * The vanilla {@code net.minecraft.client.renderer.SubmitNodeCollector} interface
 * does not exist in this Minecraft version, so this class is a standalone stub.
 * All capture methods are no-ops.
 */
public final class RemixSubmitNodeCollector {

    public RemixSubmitNodeCollector() {
    }

    public RemixVertexConsumerProvider provider() {
        return null;
    }
}
