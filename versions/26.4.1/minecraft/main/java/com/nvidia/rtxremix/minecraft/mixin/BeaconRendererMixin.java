/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.entity.BeaconBeamFade;
import com.nvidia.rtxremix.minecraft.entity.BeaconBeamSpin;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.state.BeaconRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BeaconRenderer.class)
public abstract class BeaconRendererMixin {

    /**
     * Wraps the beam's clock after a whole turn rather than a quarter, see
     * {@link BeaconBeamSpin}. Unconditional: the beam draws the same either way.
     */
    @ModifyArg(
            method = "extract(Lnet/minecraft/world/level/block/entity/BlockEntity;"
                    + "Lnet/minecraft/client/renderer/blockentity/state/BeaconRenderState;"
                    + "FLnet/minecraft/world/phys/Vec3;)V",
            at = @At(value = "INVOKE", target = "Ljava/lang/Math;floorMod(JI)I"),
            index = 1)
    private static int rtxremix$wrapBeamClockAfterAWholeTurn(int vanillaPeriod) {
        return BeaconBeamSpin.PERIOD_TICKS;
    }

    /**
     * Thins the last, open-ended stretch of the beam away as it climbs, see {@link BeaconBeamFade}: path traced, it
     * ran into the clouds and stopped there as if cut.
     */
    @Redirect(
            method = "submit(Lnet/minecraft/client/renderer/blockentity/state/BeaconRenderState;"
                    + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;"
                    + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/blockentity/BeaconRenderer;"
                    + "submitBeaconBeam(Lcom/mojang/blaze3d/vertex/PoseStack;"
                    + "Lnet/minecraft/client/renderer/SubmitNodeCollector;FFIII)V"))
    private void rtxremix$fadeIntoTheSky(PoseStack pose, SubmitNodeCollector collector, float scale, float clock,
            int start, int height, int color, BeaconRenderState state, PoseStack samePose,
            SubmitNodeCollector sameCollector, CameraRenderState camera) {
        BeaconBeamFade.Part part = (from, length, width) -> BeaconRenderer.submitBeaconBeam(
                pose, collector, BeaconRenderer.BEAM_LOCATION, 1.0f, clock, from, length, color,
                BeaconRenderer.SOLID_BEAM_RADIUS * scale * width, BeaconRenderer.BEAM_GLOW_RADIUS * scale * width);
        if (MinecraftRuntime.isRtxEnabled()) {
            BeaconBeamFade.split(state.blockPos.getY(), start, height, part);
        } else {
            part.draw(start, height, 1.0f);
        }
    }
}
