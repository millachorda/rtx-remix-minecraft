/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.BuiltChunkNeighbourhoodAccess;
import com.nvidia.rtxremix.minecraft.terrain.ChunkBuilderBlockEntityAccess;
import com.nvidia.rtxremix.minecraft.terrain.NeighbourReflagFilter;
import com.nvidia.rtxremix.minecraft.terrain.SectionLeftRenderSetQueue;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hooks into vanilla's render-section lifecycle.
 *
 * <ul>
 *   <li><b>setSectionNode:</b> Resets per-slot block-entity and snapshot state when
 *       vanilla's rotating section storage reuses a slot for a new section.
 *   <li><b>createCompileTask:</b> Records which neighbour columns the region
 *       snapshot contained, so a later chunk-load re-flag from a column the
 *       capture already read can be dropped.
 *   <li><b>setSectionMesh:</b> Tracks whether the section contains block
 *       entities and flags a mesh without renderable layers as a removal
 *       candidate. The render thread validates the live world section before
 *       removing Remix terrain because vanilla can publish temporary empty data.
 * </ul>
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class BuiltChunkMixin implements ChunkBuilderBlockEntityAccess, BuiltChunkNeighbourhoodAccess {


    @Shadow
    @Final
    public AtomicReference<SectionMesh> sectionMesh;

    @Shadow
    public abstract long getSectionNode();

    @Shadow
    public abstract AABB getBoundingBox();

    private boolean rtxremix$hasBlockEntities;

    /** Bit k set iff neighbour column (DX[k], DZ[k]) was loaded when the last region snapshot was taken. */
    private int rtxremix$snapshotMask;

    @Override
    public boolean rtxremix$hasBlockEntities() {
        return rtxremix$hasBlockEntities;
    }

    @Override
    public int rtxremix$snapshotMask() {
        return rtxremix$snapshotMask;
    }

    @Override
    public void rtxremix$clearSnapshotBit(int bit) {
        rtxremix$snapshotMask &= ~bit;
    }

    @Inject(method = "setSectionNode(J)V", at = @At("HEAD"))
    private void rtxremix$onSetSectionNode(long sectionNode, CallbackInfo ci) {
        rtxremix$hasBlockEntities = false;
        rtxremix$snapshotMask = 0;
    }

    /**
     * The probe sees exactly the columns the snapshot holds: {@code RenderRegionCache} copies
     * each section from {@code ClientLevel.getChunk(x, z)}, which returns the shared empty chunk
     * precisely when this create=false probe returns null. Vanilla builds the region while
     * extracting the frame and hands it to this call in {@code compileSections} of the same
     * frame, both on the render thread and with no chunk packet applied in between. The
     * deprecated one-argument overload delegates here.
     */
    @Inject(
            method = {
                    // Vanilla's only overload, and the wider one of a loader that
                    // gathers additional section renderers; either may be absent.
                    "createCompileTask(Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;)"
                            + "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection$SectionTask;",
                    "createCompileTask(Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;Ljava/util/List;)"
                            + "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection$SectionTask;"
            },
            at = @At("RETURN"))
    private void rtxremix$recordSnapshotNeighbourhood(CallbackInfoReturnable<?> cir) {
        // RETURN precedes the task's doTask, so a first build still reads UNCOMPILED here.
        boolean firstBuild = sectionMesh.get() == CompiledSectionMesh.UNCOMPILED;
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        long node = getSectionNode();
        int cx = SectionPos.x(node);
        int cz = SectionPos.z(node);
        int mask = 0;
        if (level != null) {
            for (int k = 0; k < NeighbourReflagFilter.NEIGHBOUR_COUNT; k++) {
                if (level.getChunk(cx + NeighbourReflagFilter.DX[k], cz + NeighbourReflagFilter.DZ[k],
                        ChunkStatus.FULL, false) != null) {
                    mask |= NeighbourReflagFilter.bit(k);
                }
            }
        }
        rtxremix$snapshotMask = mask;
        if (NeighbourReflagFilter.isIncompleteFirstBuild(firstBuild, rtxremix$distToCameraSqr(client), mask)) {
            NeighbourReflagFilter.recordIncompleteFirstBuild();
        }
    }

    /** Squared distance from the camera to the section centre, as 1.21's {@code getDistToPlayerSqr}. */
    private double rtxremix$distToCameraSqr(Minecraft client) {
        Vec3 camera = client.gameRenderer.mainCamera().position();
        AABB bb = getBoundingBox();
        double dx = bb.minX + 8.0 - camera.x;
        double dy = bb.minY + 8.0 - camera.y;
        double dz = bb.minZ + 8.0 - camera.z;
        return dx * dx + dy * dy + dz * dz;
    }

    @Inject(
            method = "setSectionMesh(Lnet/minecraft/client/renderer/chunk/SectionMesh;)"
                    + "Lnet/minecraft/client/renderer/chunk/SectionMesh;",
            at = @At("HEAD"))
    private void rtxremix$onSectionMeshSet(SectionMesh mesh, CallbackInfoReturnable<SectionMesh> cir) {
        rtxremix$hasBlockEntities = !mesh.getRenderableBlockEntities().isEmpty();

        if (mesh.hasRenderableLayers()) {
            return;
        }
        long node = getSectionNode();
        SectionLeftRenderSetQueue.enqueueEmptyCandidate(SectionPos.x(node), SectionPos.y(node), SectionPos.z(node));
    }

    @Inject(method = "reset()V", at = @At("HEAD"))
    private void rtxremix$onClear(CallbackInfo ci) {
        rtxremix$hasBlockEntities = false;
        rtxremix$snapshotMask = 0;
    }
}
