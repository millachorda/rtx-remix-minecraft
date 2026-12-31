/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

import com.nvidia.rtxremix.fabric.MeshQuadOutput;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.QuadViewImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps Indigo's bulk copy for its own quads and uses public accessors for other targets. */
@Mixin(value = QuadViewImpl.class, remap = false)
public abstract class IndigoMeshFabricMixin {
    @Inject(method = "copyTo", at = @At("HEAD"), cancellable = true)
    private void rtxremix$copyToForeignQuad(MutableQuadView target, CallbackInfo ci) {
        if (!(target instanceof MutableQuadViewImpl)) {
            MeshQuadOutput.copy((QuadView) (Object) this, target);
            ci.cancel();
        }
    }
}
