/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.math.Matrix4f;
import com.nvidia.rtxremix.minecraft.MojangMath;
import com.nvidia.rtxremix.minecraft.terrain.visibility.FrustumPlanes;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.FrustumIntersection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the frustum in the JOML form vanilla itself uses from 1.19.3 on. */
@Mixin(Frustum.class)
public abstract class FrustumMixin implements FrustumPlanes {
    @Shadow
    private double camX;
    @Shadow
    private double camY;
    @Shadow
    private double camZ;

    private FrustumIntersection rtxremix$intersection;

    @Inject(method = "calculateFrustum", at = @At("RETURN"))
    private void rtxremix$keepPlanes(Matrix4f modelView, Matrix4f projection, CallbackInfo ci) {
        rtxremix$intersection = new FrustumIntersection(
                MojangMath.toJoml(projection, new org.joml.Matrix4f())
                        .mul(MojangMath.toJoml(modelView, new org.joml.Matrix4f())));
    }

    @Inject(method = "<init>(Lnet/minecraft/client/renderer/culling/Frustum;)V", at = @At("RETURN"))
    private void rtxremix$copyPlanes(Frustum other, CallbackInfo ci) {
        rtxremix$intersection = ((FrustumPlanes) other).rtxremix$getFrustumIntersection();
    }

    @Override
    public FrustumIntersection rtxremix$getFrustumIntersection() {
        return rtxremix$intersection;
    }

    @Override
    public double rtxremix$getX() {
        return camX;
    }

    @Override
    public double rtxremix$getY() {
        return camY;
    }

    @Override
    public double rtxremix$getZ() {
        return camZ;
    }
}
