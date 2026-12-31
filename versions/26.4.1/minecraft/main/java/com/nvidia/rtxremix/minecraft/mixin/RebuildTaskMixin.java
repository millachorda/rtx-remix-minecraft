/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import com.nvidia.rtxremix.minecraft.terrain.capture.CompileTaskCancelHook;
import com.nvidia.rtxremix.minecraft.terrain.capture.CompileTaskRegionClaim;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionSnapshotRelease;
import com.nvidia.rtxremix.minecraft.terrain.capture.SectionBuildCapture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

/**
 * The section compile task: releases its region snapshot exactly when nothing can read it
 * any more, and keeps a capture build's visibility graph.
 *
 * <p>{@link CompileTaskRegionClaim} decides the owner. A worker that enters {@code doTask}
 * first owns the region and releases it when {@code doTask} returns, whichever branch vanilla
 * takes; {@code cancel} on the render thread then merely flags the task. A task cancelled
 * before any worker entered {@code doTask}, which covers {@code SectionRenderDispatcher}'s
 * queue clear and dispose since both cancel every queued task, is released by the canceller,
 * and a worker that polls it afterwards returns {@code CANCELLED} without reading the region.
 */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask")
public abstract class RebuildTaskMixin implements CompileTaskCancelHook {

    @Shadow
    @Final
    private RenderSectionRegion region;

    private final CompileTaskRegionClaim rtxremix$regionClaim = new CompileTaskRegionClaim();

    @Inject(method = "doTask", at = @At("HEAD"), cancellable = true)
    private void rtxremix$claimRegionForRun(
            SectionBufferBuilderPack buffers,
            CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult> cir) {
        if (!rtxremix$regionClaim.tryBeginRun()) {
            cir.setReturnValue(SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult.CANCELLED);
        }
    }

    /** Called from {@code SectionTaskMixin}: a compile task inherits its {@code cancel}. */
    @Override
    public void rtxremix$onCancelled() {
        if (rtxremix$regionClaim.tryClaimUnrun()) {
            ((RegionSnapshotRelease) region).rtxremix$release();
        }
    }

    /**
     * Vanilla stores a compile with no meshed layers and no block entities as
     * {@code CompiledSectionMesh.EMPTY}, which sees through every face. A capture build meshes
     * nothing for vanilla by design, so when it captured geometry the section keeps its
     * compiled mesh, and with it the visibility graph the occlusion walk reads, as 1.21.1 kept
     * its compiled section.
     */
    @ModifyArg(
            method = "doTask",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;"
                            + "setSectionMesh(Lnet/minecraft/client/renderer/chunk/SectionMesh;)"
                            + "Lnet/minecraft/client/renderer/chunk/SectionMesh;"))
    private SectionMesh rtxremix$keepCapturedVisibility(
            SectionMesh mesh, @Local CompiledSectionMesh compiledSectionMesh) {
        boolean captured = SectionBuildCapture.takeCapturedGeometry();
        return captured && mesh == CompiledSectionMesh.EMPTY ? compiledSectionMesh : mesh;
    }

    @Inject(method = "doTask", at = @At("RETURN"))
    private void rtxremix$releaseRegion(
            SectionBufferBuilderPack buffers, CallbackInfoReturnable<?> cir) {
        ((RegionSnapshotRelease) region).rtxremix$release();
    }
}
