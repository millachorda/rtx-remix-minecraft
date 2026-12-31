/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.capture.CompileTaskCancelHook;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells a compile task it was cancelled; {@code cancel} is declared once for every section task. */
@Mixin(SectionRenderDispatcher.RenderSection.SectionTask.class)
public abstract class SectionTaskMixin {
    @Inject(method = "cancel", at = @At("TAIL"))
    private void rtxremix$notifyCancelled(CallbackInfo ci) {
        if (this instanceof CompileTaskCancelHook task) {
            task.rtxremix$onCancelled();
        }
    }
}
