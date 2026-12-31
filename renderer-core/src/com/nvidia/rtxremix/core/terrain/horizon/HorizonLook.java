/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.core.terrain.horizon;

/**
 * How a horizon cell's top face is drawn, in the terms the far-terrain mesh
 * already uses for captured quads: the material bucket and category, the
 * vertex tint, the packed sprite bounds, and the UV origin and per-block span.
 * A world-aligned look (water) maps UVs from world position over its span.
 */
public record HorizonLook(String bucket, int category, int color, int boundsMin, int boundsMax,
                          float u0, float v0, float du, float dv) {
}
