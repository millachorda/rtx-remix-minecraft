/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.loader;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import net.neoforged.neoforge.client.submit.RenderPhaseKey;
import net.neoforged.neoforge.client.submit.RenderPhaseKeys;

/** NeoForge's {@code submitSpecial} extension point. Every loader module supplies this class. */
public abstract class LoaderSubmitNodeCollector implements SubmitNodeCollector {
    /** Captures one node outside vanilla's submission methods. */
    protected abstract void captureSpecialNode(SubmitNode submitNode);

    @Override
    public <T extends SubmitNode, S extends T> void submitSpecial(RenderPhaseKey<T> phaseKey, S submitNode) {
        if (!isUncapturedPhase(phaseKey)) {
            captureSpecialNode(submitNode);
        }
    }

    private static boolean isUncapturedPhase(RenderPhaseKey<?> phaseKey) {
        return phaseKey == RenderPhaseKeys.OUTLINE
                || phaseKey == RenderPhaseKeys.SHADOWS
                || phaseKey == RenderPhaseKeys.SHAPE_OUTLINES
                || phaseKey == RenderPhaseKeys.TRANSLUCENT_GIZMOS
                || phaseKey == RenderPhaseKeys.ALWAYS_ON_TOP
                || phaseKey == RenderPhaseKeys.BREAKING_OVERLAY
                || phaseKey == RenderPhaseKeys.WATER_MASK;
    }
}
