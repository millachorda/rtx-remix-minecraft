/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.fabric.mixin;

import com.nvidia.rtxremix.fabric.MeshQuadOutput;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.EncodingFormat;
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

    /**
     * This Indigo's copy skips the header, and with it the cull face, the light face and which
     * normals are set. Later versions copy all of it but the material, as done here.
     */
    @Inject(method = "copyTo", at = @At("RETURN"))
    private void rtxremix$copyHeader(MutableQuadView target, CallbackInfo ci) {
        if (target instanceof MutableQuadViewImpl quad) {
            QuadViewImpl source = (QuadViewImpl) (Object) this;
            RenderMaterial material = quad.material();
            // The flags are the header's first word.
            quad.data()[quad.vertexStart() - EncodingFormat.HEADER_STRIDE] =
                    source.data()[source.vertexStart() - EncodingFormat.HEADER_STRIDE];
            quad.material(material);
        }
    }
}
