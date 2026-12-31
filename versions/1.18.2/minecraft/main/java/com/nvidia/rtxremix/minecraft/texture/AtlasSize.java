/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.texture;

/** The pixel size a texture atlas was last stitched at. */
public interface AtlasSize {
    int rtxremix$atlasWidth();

    int rtxremix$atlasHeight();
}
