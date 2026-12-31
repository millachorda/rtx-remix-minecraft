/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.visibility;

import org.joml.FrustumIntersection;

/** A frustum's planes as JOML tests them, and the camera position they are relative to. */
public interface FrustumPlanes {
    FrustumIntersection rtxremix$getFrustumIntersection();

    double rtxremix$getX();

    double rtxremix$getY();

    double rtxremix$getZ();
}
