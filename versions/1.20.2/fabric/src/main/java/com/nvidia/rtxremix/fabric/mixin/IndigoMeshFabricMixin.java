/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

import com.nvidia.rtxremix.fabric.MeshQuadOutput;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps Indigo's bulk copy for its own emitters and uses public accessors for other emitters. */
@Mixin(value = com.nvidia.rtxremix.minecraft.terrain.capture.IndigoContext.class, remap = false)
abstract class IndigoMeshFabricMixin {
    @Inject(method = "outputTo", at = @At("HEAD"), cancellable = true)
    private void rtxremix$outputToForeignEmitter(Object emitter, CallbackInfo ci) {
        if (emitter != null && !emitter.toString().contains("MutableQuadView")) {
            MeshQuadOutput.output((Mesh) (Object) this, (net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter) emitter);
            ci.cancel();
        }
    }
}