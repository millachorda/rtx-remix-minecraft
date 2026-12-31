/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.loader;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.submit.SubmitNode;

/** Fabric submits nothing outside vanilla's methods. Every loader module supplies this class. */
public abstract class LoaderSubmitNodeCollector implements SubmitNodeCollector {
    /** Captures one node outside vanilla's submission methods. */
    protected abstract void captureSpecialNode(SubmitNode submitNode);
}
