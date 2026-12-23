/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

/** Mixin for multipart baked model rendering. */
@Mixin(/* target to be adapted */)
public abstract class MultipartBakedModelFabricMixin {
    // Will inject terrain hook rendering
}

/** Mixin for weighted baked model rendering. */
@Mixin(/* target to be adapted */)
public abstract class WeightedBakedModelFabricMixin {
    // Will inject terrain hook rendering
}

/** Mixin for entity model layer rendering. */
@Mixin(/* target to be adapted */)
public abstract class CopperBeaconBlockEntityMixin {
    // Entity rendering hook
}