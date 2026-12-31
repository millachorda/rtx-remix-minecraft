/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.neoforge;

/**
 * Implemented by NeoForge's vanilla model composites so their children, rather
 * than NeoForge-injected methods on the composite itself, decide whether the
 * extended model path is needed.
 */
public interface NeoForgeModelComposition {
    boolean rtxremix$hasCustomChildren();
}
