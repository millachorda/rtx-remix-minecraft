/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.visibility.FrustumPlanes;
import com.nvidia.rtxremix.minecraft.terrain.visibility.VisibilityGraphBuffers;
import com.nvidia.rtxremix.minecraft.terrain.visibility.TimeSlicedWorkQueue;
import com.nvidia.rtxremix.minecraft.terrain.visibility.HierarchicalFrustumCuller;
import com.nvidia.rtxremix.minecraft.terrain.visibility.FarChunkProbe;
import com.nvidia.rtxremix.minecraft.terrain.visibility.ChunkSlotMoveLog;
import com.nvidia.rtxremix.minecraft.terrain.visibility.ChunkInfoPool;
import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkFrustumIndexBuild;
import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkFrustumIndex;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.google.common.collect.Queues;
import org.joml.FrustumIntersection;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelRenderer.RenderChunkInfo;
import net.minecraft.client.renderer.LevelRenderer.RenderChunkStorage;
import net.minecraft.client.renderer.LevelRenderer.RenderInfoMap;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.phys.Vec3;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * Takes over vanilla's chunk visibility preparation, part of {@code LevelRenderer} before 1.20.2, on three fronts: it runs
 * the full visibility walk on a dedicated low-priority executor so long view
 * distances cannot starve terrain capture or the render thread, it builds and
 * publishes the coarse {@code BuiltChunkFrustumIndex} that bulk-accepts or
 * rejects section groups before any exact per-chunk frustum test, and it
 * time-slices vanilla's incremental propagation on the render thread through a
 * per-frame budget so a chunk-load burst cannot stall a frame.
 *
 * <p>It also labels each phase for the profiler.
 */
@Mixin(LevelRenderer.class)
public abstract class ChunkRenderingDataPreparerMixin {
    @Shadow
    @Final
    private AtomicReference<RenderChunkStorage> renderChunkStorage;

    /** Vanilla's neighbour order; the walk must visit directions in this order. */
    @Shadow
    @Final
    private static Direction[] DIRECTIONS;

    /** Ray-march step of vanilla's far-chunk probe, {@code ceil(sqrt(3) * 16)} blocks. */
    @Shadow
    @Final
    private static double CEILED_SECTION_DIAGONAL;

    @Shadow
    @Final
    private ObjectArrayList<RenderChunkInfo> renderChunksInFrustum;

    /** When vanilla next repeats a full walk that met a section without its neighbours. */
    @Shadow
    @Final
    private AtomicLong nextFullUpdateMillis;

    @Shadow
    private ViewArea viewArea;

    @Shadow
    private ClientLevel level;

    /** Vanilla's neighbour lookup: null beyond the view distance or the world's height. */
    @Shadow
    protected abstract ChunkRenderDispatcher.RenderChunk getRelativeFrom(
            BlockPos cameraSectionOrigin, ChunkRenderDispatcher.RenderChunk chunk, Direction direction);

    /** Vanilla's test for a section at the rim of the view distance, whose neighbours never load. */
    @Shadow
    protected abstract boolean closeToBorder(BlockPos cameraSectionOrigin, ChunkRenderDispatcher.RenderChunk chunk);

    /**
     * {@code -Drtxremix.vanillaVisibilityWalk=true} leaves the visibility walk to vanilla with
     * RTX on. The port below must produce vanilla's visible set exactly; this is how to check
     * that on a live world, together with {@code -Drtxremix.logVisibleSet=true}, which logs
     * the size and a position hash of every full walk's result whenever it changes. Run the
     * same camera with and without the switch and compare the last line each logged.
     */
    private static final boolean rtxremix$VANILLA_WALK = Boolean.getBoolean("rtxremix.vanillaVisibilityWalk");
    private static final boolean rtxremix$LOG_VISIBLE_SET = Boolean.getBoolean("rtxremix.logVisibleSet");
    private static long rtxremix$lastVisibleSetSignature;
    private static final ExecutorService rtxremix$visibilityExecutor =
            Executors.newSingleThreadExecutor(task -> {
                Thread thread = new Thread(task, "RTX Remix chunk visibility");
                thread.setDaemon(true);
                thread.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 2));
                return thread;
            });

    private static final ThreadLocal<BuiltChunkFrustumIndexBuild> rtxremix$frustumIndexBuild =
            new ThreadLocal<>();

    private volatile BuiltChunkFrustumIndex rtxremix$frustumIndex;

    /**
     * Cullers taken back from retired indices, for the next build to refill. Two suffice: one
     * behind the published index, one being filled. Offered by whichever side wins the retire
     * (see {@link BuiltChunkFrustumIndex#tryRetire}), polled by the visibility thread.
     */
    private final ConcurrentLinkedQueue<HierarchicalFrustumCuller<RenderChunkInfo>> rtxremix$cullerPool =
            new ConcurrentLinkedQueue<>();

    /**
     * Per-frame budget for vanilla's incremental visibility propagation. After a chunk-load
     * burst the propagation can seed a walk of thousands of sections; unbudgeted, one such
     * walk cost 25 ms on the render thread. The poll floor keeps the fringe advancing even
     * when the frame is already late.
     */
    private static final long rtxremix$PROPAGATION_BUDGET_NANOS = 1_500_000L;
    private static final int rtxremix$PROPAGATION_MINIMUM_POLLS = 64;

    /**
     * Seeds and partially walked sections carried across frames. Its entries belong to the
     * visibility state that produced them, so a publish or a storage swap empties it.
     */
    private final TimeSlicedWorkQueue<Object> rtxremix$propagationQueue = new TimeSlicedWorkQueue<>(
            rtxremix$PROPAGATION_BUDGET_NANOS, rtxremix$PROPAGATION_MINIMUM_POLLS, System::nanoTime);
    /** The state whose entries {@link #rtxremix$propagationQueue} holds. */
    private Object rtxremix$propagationState;
    /** The state vanilla loaded for the current frame's propagation. */
    private Object rtxremix$frameState;

    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$storageScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$frustumScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$prepareScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$graphScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$seedScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$walkScope = new ThreadLocal<>();

    /** Vanilla has waited for the walk in flight and is about to build the new storage's empty state. */
    @Inject(
            method = "allChanged",
            at = @At(
                    value = "NEW",
                    target = "(I)Lnet/minecraft/client/renderer/LevelRenderer$RenderChunkStorage;"))
    private void rtxremix$storageChanged(CallbackInfo ci) {
        rtxremix$openGraphScope(rtxremix$storageScope, "ChunkVisibility.setStorage");
        // The empty state takes the current buffers; size them for the new storage first.
        rtxremix$resetVisibility(viewArea.chunks.length);
        rtxremix$closeGraphScope(rtxremix$storageScope);
    }

    @Inject(method = "setLevel", at = @At("RETURN"))
    private void rtxremix$storageDropped(ClientLevel world, CallbackInfo ci) {
        if (world == null) {
            rtxremix$resetVisibility(0);
        }
    }

    private void rtxremix$resetVisibility(int chunkCount) {
        VisibilityGraphBuffers.configure(chunkCount);
        BuiltChunkFrustumIndex retired = rtxremix$frustumIndex;
        rtxremix$frustumIndex = null;
        if (retired != null) {
            retired.tryRetire();
        }
        // Capacities were sized for the old storage; let the next builds grow fresh.
        rtxremix$cullerPool.clear();
        rtxremix$frustumIndexBuild.remove();
        rtxremix$propagationQueue.clear();
        rtxremix$propagationState = null;
        rtxremix$frameState = null;
    }

    @Inject(method = "applyFrustum", at = @At("HEAD"), cancellable = true)
    private void rtxremix$frustumHead(Frustum frustum, CallbackInfo ci) {
        rtxremix$openGraphScope(rtxremix$frustumScope, "ChunkVisibility.applyFrustum", renderChunksInFrustum.size());
        if (MinecraftRuntime.isRtxEnabled() && rtxremix$applyFrustumIndex(frustum)) {
            rtxremix$captureCount(rtxremix$frustumScope, renderChunksInFrustum.size());
            rtxremix$closeGraphScope(rtxremix$frustumScope);
            ci.cancel();
        }
    }

    @Inject(method = "applyFrustum", at = @At("RETURN"))
    private void rtxremix$frustumReturn(Frustum frustum, CallbackInfo ci) {
        rtxremix$captureCount(rtxremix$frustumScope, renderChunksInFrustum.size());
        rtxremix$closeGraphScope(rtxremix$frustumScope);
    }

    @Inject(
            method = "setupRender",
            at = @At(
                    value = "INVOKE_STRING",
                    target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V",
                    args = "ldc=update"))
    private void rtxremix$prepareHead(
            Camera camera, Frustum frustum, boolean hasForcedFrustum, boolean spectator, CallbackInfo ci) {
        rtxremix$openGraphScope(rtxremix$prepareScope, "ChunkVisibility.prepare", renderChunksInFrustum.size());
    }

    @Inject(method = "setupRender", at = @At("RETURN"))
    private void rtxremix$prepareReturn(
            Camera camera, Frustum frustum, boolean hasForcedFrustum, boolean spectator, CallbackInfo ci) {
        rtxremix$closeGraphScope(rtxremix$prepareScope);
    }

    @Redirect(
            method = "setupRender",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/Util;backgroundExecutor()Ljava/util/concurrent/ExecutorService;"
            ))
    private ExecutorService rtxremix$visibilityExecutor() {
        return MinecraftRuntime.isRtxEnabled()
                ? rtxremix$visibilityExecutor
                : Util.backgroundExecutor();
    }

    /**
     * A full walk is about to construct its state: hand it the other buffer set. Runs for
     * vanilla's walk too, since the reused set, list and map are what its state is made of.
     */
    @Dynamic("Synthetic lambda is method_38548 under Fabric intermediary and m_194334_ under Forge SRG")
    @Inject(
            method = {"lambda$setupRender$1", "method_38548", "m_194334_"},
            at = @At("HEAD"),
            remap = false)
    private void rtxremix$beginFrustumIndex(
            Camera camera,
            Vec3 cameraPos,
            boolean spectator,
            CallbackInfo ci) {
        VisibilityGraphBuffers.rotate();
        if (MinecraftRuntime.isRtxEnabled()) {
            rtxremix$frustumIndexBuild.set(new BuiltChunkFrustumIndexBuild(
                    ChunkSlotMoveLog.RENDER_THREAD.sequence(), rtxremix$cullerPool.poll()));
        } else {
            rtxremix$frustumIndexBuild.remove();
            rtxremix$frustumIndex = null;
        }
    }

    @Dynamic("Synthetic lambda is method_38548 under Fabric intermediary and m_194334_ under Forge SRG")
    @Redirect(
            method = {"lambda$setupRender$1", "method_38548", "m_194334_"},
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/atomic/AtomicReference;set(Ljava/lang/Object;)V"
            ),
            remap = false)
    private void rtxremix$publishFrustumIndex(
            AtomicReference<Object> stateReference,
            Object state) {
        BuiltChunkFrustumIndexBuild build = rtxremix$frustumIndexBuild.get();
        rtxremix$frustumIndexBuild.remove();
        // Published even when slots were re-originned during the walk: the walk takes tens of
        // milliseconds, and discarding a build that saw a move would leave every chunk on
        // vanilla's exact per-chunk test for several frames.
        //
        // Reconciled from the move sequence the build STARTED at, never the current one:
        // anything that moved mid-walk is indexed against bounds that are already stale, so the
        // first apply must replay those moves. Starting from the current sequence would skip
        // them and silently drop the moved geometry.
        BuiltChunkFrustumIndex superseded = rtxremix$frustumIndex;
        rtxremix$frustumIndex = build != null ? build.publish(state) : null;
        stateReference.set(state);
        rtxremix$recycle(superseded);
    }

    /**
     * Returns a superseded index's culler to the pool unless the render thread is inside a use
     * of it, in which case that use retires it when it ends.
     */
    private void rtxremix$recycle(BuiltChunkFrustumIndex superseded) {
        if (superseded == null) {
            return;
        }
        HierarchicalFrustumCuller<RenderChunkInfo> culler = superseded.tryRetire();
        if (culler != null && rtxremix$cullerPool.size() < 2) {
            rtxremix$cullerPool.offer(culler);
        }
    }

    /** Ends a render-thread use; recycles the index if a publish superseded it meanwhile. */
    private void rtxremix$releaseIndex(BuiltChunkFrustumIndex index) {
        index.release();
        if (rtxremix$frustumIndex != index) {
            rtxremix$recycle(index);
        }
    }

    @Redirect(
            method = "updateRenderChunks",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/LinkedHashSet;add(Ljava/lang/Object;)Z"
            ))
    private boolean rtxremix$indexVisibleChunk(LinkedHashSet<RenderChunkInfo> chunks, Object chunkInfo) {
        return rtxremix$visit(chunks, (RenderChunkInfo) chunkInfo);
    }

    private boolean rtxremix$visit(LinkedHashSet<RenderChunkInfo> chunks, RenderChunkInfo chunkInfo) {
        if (!chunks.add(chunkInfo)) {
            return false;
        }

        BuiltChunkFrustumIndexBuild build = rtxremix$frustumIndexBuild.get();
        if (build != null) {
            build.add(chunks, chunkInfo);
            return true;
        }

        // Indexed unconditionally once the set matches: the entry is built from the chunk's
        // current bounds, so it is accurate regardless of what moved earlier. Gating this on the
        // origin epoch would silently leave the chunk out of an index that the apply path now
        // reconciles and keeps using, and an unindexed chunk is never drawn.
        BuiltChunkFrustumIndex index = rtxremix$frustumIndex;
        if (index != null && index.chunks() == chunks && index.tryAcquire()) {
            try {
                index.add(chunkInfo);
            } finally {
                rtxremix$releaseIndex(index);
            }
        }
        return true;
    }

    @Inject(
            method = "setupRender",
            at = @At(
                    value = "INVOKE_STRING",
                    target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V",
                    args = "ldc=partial_update"))
    private void rtxremix$graphHead(
            Camera camera, Frustum frustum, boolean hasForcedFrustum, boolean spectator, CallbackInfo ci) {
        rtxremix$openGraphScope(rtxremix$graphScope, "ChunkVisibility.rebuildGraph", renderChunksInFrustum.size());
    }

    @Inject(
            method = "setupRender",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/atomic/AtomicBoolean;set(Z)V"))
    private void rtxremix$graphReturn(
            Camera camera, Frustum frustum, boolean hasForcedFrustum, boolean spectator, CallbackInfo ci) {
        rtxremix$budgetHit(rtxremix$graphScope, rtxremix$propagationQueue.budgetHit());
        rtxremix$closeGraphScope(rtxremix$graphScope);
    }

    /** Remembers which state vanilla propagates into this frame; re-reading it could see a newer one. */
    @ModifyExpressionValue(
            method = "setupRender",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/atomic/AtomicReference;get()Ljava/lang/Object;"))
    private Object rtxremix$rememberFrameState(Object state) {
        rtxremix$frameState = state;
        return state;
    }

    // Vanilla only propagates when new seeds arrived. Sections left over from a budgeted
    // slice must keep draining even on frames with no new seeds.
    @Redirect(
            method = "setupRender",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/BlockingQueue;isEmpty()Z",
                    ordinal = 0
            ))
    private boolean rtxremix$noPropagationWork(BlockingQueue<?> seeds) {
        if (!MinecraftRuntime.isRtxEnabled()) {
            return seeds.isEmpty();
        }
        rtxremix$dropForeignPropagationWork();
        return seeds.isEmpty() && !rtxremix$propagationQueue.hasPendingWork();
    }

    // Vanilla drains the seeds into a fresh deque and walks it to completion. Handing it the
    // persistent sliced queue instead bounds the walk to this frame's budget and resumes it
    // from the same entries next frame.
    @Redirect(
            method = "setupRender",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/google/common/collect/Queues;newArrayDeque()Ljava/util/ArrayDeque;",
                    remap = false
            ))
    private ArrayDeque<Object> rtxremix$propagationWorkQueue() {
        if (!MinecraftRuntime.isRtxEnabled()) {
            rtxremix$propagationQueue.clear();
            return Queues.newArrayDeque();
        }
        rtxremix$propagationQueue.beginSlice();
        return rtxremix$propagationQueue;
    }

    /** Leftover entries index into the state that produced them; a publish invalidates them. */
    private void rtxremix$dropForeignPropagationWork() {
        if (rtxremix$propagationState != rtxremix$frameState) {
            rtxremix$propagationQueue.clear();
            rtxremix$propagationState = rtxremix$frameState;
        }
    }

    @Inject(method = "initializeQueueForFullUpdate", at = @At("HEAD"))
    private void rtxremix$seedHead(
            Camera camera,
            Queue<?> queue,
            CallbackInfo ci) {
        rtxremix$openGraphScope(rtxremix$seedScope, "ChunkVisibility.seedQueue", rtxremix$sizeOf(queue));
    }

    @Inject(method = "initializeQueueForFullUpdate", at = @At("RETURN"))
    private void rtxremix$seedReturn(
            Camera camera,
            Queue<?> queue,
            CallbackInfo ci) {
        rtxremix$closeGraphScope(rtxremix$seedScope);
    }

    /**
     * Vanilla's walk allocates on every step of its far-chunk probe: for each neighbour more
     * than 60 blocks from the camera it ray-marches from the neighbour's near corner back
     * toward the camera in {@link #CEILED_SECTION_DIAGONAL}-block steps, creating a Vec3d for the remaining
     * offset, a Vec3d for the advanced point and a BlockPos for the lookup each time. At render
     * distance 32 that is most of the garbage the collector cleans up while the game runs, and
     * the collector's concurrent work is what stretches frames. This port keeps vanilla's
     * traversal, arithmetic and evaluation order and holds the ray in doubles and one mutable
     * position, so the visible set is identical and the walk allocates only graph nodes.
     */
    @Inject(method = "updateRenderChunks", at = @At("HEAD"), cancellable = true)
    private void rtxremix$walkVisibleGraph(
            LinkedHashSet<RenderChunkInfo> chunks,
            RenderInfoMap infos,
            Vec3 cameraPos,
            Queue<RenderChunkInfo> queue,
            boolean culling,
            CallbackInfo ci) {
        rtxremix$openGraphScope(rtxremix$walkScope, "ChunkVisibility.walkVisibleGraph", rtxremix$sizeOf(queue));
        if (!MinecraftRuntime.isRtxEnabled() || rtxremix$VANILLA_WALK) {
            return;
        }
        try {
            rtxremix$walk(chunks, infos, cameraPos, queue, culling);
        } finally {
            rtxremix$closeGraphScope(rtxremix$walkScope);
        }
        if (rtxremix$LOG_VISIBLE_SET) rtxremix$logVisibleSet("port", chunks);
        ci.cancel();
    }

    @Inject(method = "updateRenderChunks", at = @At("RETURN"))
    private void rtxremix$walkReturn(
            LinkedHashSet<RenderChunkInfo> chunks,
            RenderInfoMap infos,
            Vec3 cameraPos,
            Queue<RenderChunkInfo> queue,
            boolean culling,
            CallbackInfo ci) {
        rtxremix$closeGraphScope(rtxremix$walkScope);
        if (rtxremix$LOG_VISIBLE_SET) rtxremix$logVisibleSet("vanilla", chunks);
    }

    /** Order-independent signature of the visible set: size and a hash of every section origin. */
    private static void rtxremix$logVisibleSet(String walk, LinkedHashSet<RenderChunkInfo> chunks) {
        long hash = 0;
        for (RenderChunkInfo info : chunks) {
            hash += (info.chunk.getOrigin().asLong() * 0x9E3779B97F4A7C15L) ^ 0x632BE59BD9B4E019L;
        }
        long signature = hash ^ ((long) chunks.size() << 48);
        if (signature != rtxremix$lastVisibleSetSignature) {
            rtxremix$lastVisibleSetSignature = signature;
            MinecraftRuntime.LOGGER.info("Visible set ({} walk): {} sections, hash {}",
                    walk, chunks.size(), Long.toHexString(hash));
        }
    }

    private void rtxremix$walk(
            LinkedHashSet<RenderChunkInfo> chunks,
            RenderInfoMap infos,
            Vec3 cameraPos,
            Queue<RenderChunkInfo> queue,
            boolean culling) {
        ViewArea storage = viewArea;
        ChunkInfoPool infoPool = VisibilityGraphBuffers.infoPool(chunks);
        Direction[] directions = DIRECTIONS;
        LevelHeightAccessor world = level;
        BlockPos cameraSectionOrigin = new BlockPos(
                Mth.floor(cameraPos.x / 16.0) * 16,
                Mth.floor(cameraPos.y / 16.0) * 16,
                Mth.floor(cameraPos.z / 16.0) * 16);
        int cameraSectionCenterX = cameraSectionOrigin.getX() + 8;
        int cameraSectionCenterY = cameraSectionOrigin.getY() + 8;
        int cameraSectionCenterZ = cameraSectionOrigin.getZ() + 8;
        // Vanilla sets the entity view scale here, on whichever thread walks.
        Options options = Minecraft.getInstance().options;
        Entity.setViewScale(Mth.clamp(options.getEffectiveRenderDistance() / 8.0, 1.0, 2.5)
                * options.entityDistanceScaling);
        // One position serves every probed step of every probe in the walk, where vanilla
        // allocated a fresh BlockPos per step. Sound while getRenderChunkAt only derives
        // array indices from the position it is handed; a lookup that kept or keyed by it
        // would alias every probe to the last step.
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        FarChunkProbe.GraphLookup graph = (x, y, z) -> {
            ChunkRenderDispatcher.RenderChunk passed = storage.getRenderChunkAt(probe.set(x, y, z));
            return passed != null && infos.get(passed) != null;
        };

        while (!queue.isEmpty()) {
            RenderChunkInfo chunkInfo = queue.poll();
            ChunkRenderDispatcher.RenderChunk chunk = chunkInfo.chunk;
            rtxremix$visit(chunks, chunkInfo);
            BlockPos origin = chunk.getOrigin();
            boolean far = Math.abs(origin.getX() - cameraSectionOrigin.getX()) > 60
                    || Math.abs(origin.getY() - cameraSectionOrigin.getY()) > 60
                    || Math.abs(origin.getZ() - cameraSectionOrigin.getZ()) > 60;

            Direction awayFromCamera = Direction.getNearest(
                    origin.getX() - cameraSectionOrigin.getX(),
                    origin.getY() - cameraSectionOrigin.getY(),
                    origin.getZ() - cameraSectionOrigin.getZ());

            for (Direction direction : directions) {
                ChunkRenderDispatcher.RenderChunk neighbour = getRelativeFrom(cameraSectionOrigin, chunk, direction);
                if (neighbour == null) {
                    if (!closeToBorder(cameraSectionOrigin, chunk)) {
                        nextFullUpdateMillis.set(System.currentTimeMillis() + 500L);
                    }
                    continue;
                }
                if (culling && chunkInfo.hasDirection(direction.getOpposite())) {
                    continue;
                }
                if (culling && chunkInfo.hasSourceDirections()) {
                    ChunkRenderDispatcher.CompiledChunk data = chunk.getCompiledChunk();
                    boolean visibleThrough = false;
                    for (int i = 0; i < directions.length; i++) {
                        if (chunkInfo.hasSourceDirection(i)
                                && data.facesCanSeeEachother(directions[i].getOpposite(), direction)) {
                            visibleThrough = true;
                            break;
                        }
                    }
                    if (!visibleThrough) {
                        continue;
                    }
                }
                // Before 1.18.2 a far section must also be entered from the camera's side, or
                // have its neighbour on that side in the graph already.
                if (culling && far && chunkInfo.hasSourceDirections()
                        && !chunkInfo.hasSourceDirection(awayFromCamera.ordinal())) {
                    ChunkRenderDispatcher.RenderChunk nearer =
                            getRelativeFrom(cameraSectionOrigin, chunk, awayFromCamera.getOpposite());
                    if (nearer == null || infos.get(nearer) == null) {
                        continue;
                    }
                }
                if (culling && far) {
                    BlockPos neighbourOrigin = neighbour.getOrigin();
                    boolean reaches = FarChunkProbe.reachesCamera(
                            neighbourOrigin.getX(), neighbourOrigin.getY(), neighbourOrigin.getZ(),
                            direction.getAxis(),
                            cameraSectionCenterX, cameraSectionCenterY, cameraSectionCenterZ,
                            cameraPos.x, cameraPos.y, cameraPos.z,
                            CEILED_SECTION_DIAGONAL,
                            world.getMaxBuildHeight(), world.getMinBuildHeight(),
                            graph);
                    if (!reaches) {
                        continue;
                    }
                }

                RenderChunkInfo neighbourInfo = infos.get(neighbour);
                if (neighbourInfo != null) {
                    neighbourInfo.addSourceDirection(direction);
                } else if (neighbour.hasAllNeighbors()) {
                    RenderChunkInfo discovered = infoPool.acquire(neighbour, direction, chunkInfo.step + 1);
                    discovered.setDirections(chunkInfo.directions, direction);
                    queue.add(discovered);
                    infos.put(neighbour, discovered);
                } else if (!closeToBorder(cameraSectionOrigin, chunk)) {
                    nextFullUpdateMillis.set(System.currentTimeMillis() + 500L);
                }
            }
        }
    }

    private static int rtxremix$sizeOf(Queue<?> values) {
        return values == null ? -1 : values.size();
    }

    private static void rtxremix$openGraphScope(ThreadLocal<ArrayDeque<ProfileScope>> holder, String phaseName) {
        rtxremix$openGraphScope(holder, phaseName, -1);
    }

    private static void rtxremix$openGraphScope(ThreadLocal<ArrayDeque<ProfileScope>> holder, String phaseName, int captureCount) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            holder.set(stack);
        }
        ProfileScope scope = ProfileScope.begin(phaseName);
        if (captureCount >= 0) {
            scope.captureCount(captureCount);
        }
        stack.push(scope);
    }

    private static void rtxremix$captureCount(ThreadLocal<ArrayDeque<ProfileScope>> holder, int captureCount) {
        if (!ProfileScope.isDeepProfilingEnabled() || captureCount < 0) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack != null && !stack.isEmpty()) {
            stack.peek().captureCount(captureCount);
        }
    }

    private static void rtxremix$scannedChunkCount(ThreadLocal<ArrayDeque<ProfileScope>> holder, int scanned) {
        if (!ProfileScope.isDeepProfilingEnabled() || scanned < 0) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack != null && !stack.isEmpty()) {
            stack.peek().scannedChunkCount(scanned);
        }
    }

    private static void rtxremix$budgetHit(ThreadLocal<ArrayDeque<ProfileScope>> holder, boolean budgetHit) {
        if (!ProfileScope.isDeepProfilingEnabled() || !budgetHit) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack != null && !stack.isEmpty()) {
            stack.peek().budgetHit(true);
        }
    }

    private static void rtxremix$closeGraphScope(ThreadLocal<ArrayDeque<ProfileScope>> holder) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack != null && !stack.isEmpty()) {
            ProfileScope scope = stack.pop();
            if (stack.isEmpty()) {
                holder.remove();
            }
            scope.close();
        } else if (stack != null) {
            holder.remove();
        }
    }

    private boolean rtxremix$applyFrustumIndex(Frustum frustum) {
        BuiltChunkFrustumIndex index = rtxremix$frustumIndex;
        if (index == null || index.state() != renderChunkStorage.get() || !index.tryAcquire()) {
            return false;
        }
        try {
            renderChunksInFrustum.clear();
            // Slots re-originned since this index was last reconciled may have left their
            // cached cells; the index re-buckets exactly those sections before it is queried.
            index.reconcile(ChunkSlotMoveLog.RENDER_THREAD);
            rtxremix$scannedChunkCount(rtxremix$frustumScope, index.size());

            FrustumPlanes accessor = (FrustumPlanes) (Object) frustum;
            FrustumIntersection intersection = accessor.rtxremix$getFrustumIntersection();
            double frustumX = accessor.rtxremix$getX();
            double frustumY = accessor.rtxremix$getY();
            double frustumZ = accessor.rtxremix$getZ();
            index.forEachVisible(
                    (minX, minY, minZ, maxX, maxY, maxZ) -> {
                        int classification = intersection.intersectAab(
                                (float) (minX - frustumX),
                                (float) (minY - frustumY),
                                (float) (minZ - frustumZ),
                                (float) (maxX - frustumX),
                                (float) (maxY - frustumY),
                                (float) (maxZ - frustumZ));
                        if (classification == FrustumIntersection.INSIDE) {
                            return HierarchicalFrustumCuller.INSIDE;
                        }
                        if (classification == FrustumIntersection.INTERSECT) {
                            return HierarchicalFrustumCuller.INTERSECT;
                        }
                        return HierarchicalFrustumCuller.OUTSIDE;
                    },
                    info -> frustum.isVisible(info.chunk.bb),
                    renderChunksInFrustum::add);
            return true;
        } finally {
            rtxremix$releaseIndex(index);
        }
    }
}
