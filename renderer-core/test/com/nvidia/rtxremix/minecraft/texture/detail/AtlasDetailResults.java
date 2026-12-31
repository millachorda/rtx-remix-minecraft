/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture.detail;

/** Builds generated detail by hand for tests in other packages. */
public final class AtlasDetailResults {
    private AtlasDetailResults() {}

    public static DetailSynthesizer.Result of(int width, int height, byte[] albedo, byte[] normal, byte[] roughness) {
        return new DetailSynthesizer.Result(width, height, albedo, normal, roughness, null);
    }
}
