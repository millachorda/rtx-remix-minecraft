/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.terrain.capture;

/** Implemented by section compile tasks, which release their region when cancelled before running. */
public interface CompileTaskCancelHook {
    void rtxremix$onCancelled();
}
