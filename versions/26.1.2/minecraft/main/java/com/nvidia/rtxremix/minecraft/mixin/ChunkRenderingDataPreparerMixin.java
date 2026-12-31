/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import java.util.ArrayList;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.client.Camera;
import com.nvidia.rtxremix.minecraft.terrain.visibility.VisibilityGraphBuffers;
import com.nvidia.rtxremix.minecraft.terrain.visibility.TimeSlicedWorkQueue;
import com.nvidia.rtxremix.minecraft.terrain.visibility.RenderableChunksBuffers;
import com.nvidia.rtxremix.minecraft.terrain.visibility.FarChunkProbe;
import com.nvidia.rtxremix.minecraft.terrain.visibility.ChunkInfoPool;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.google.common.collect.Queues;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import net.minecraft.client.renderer.Octree;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.SectionOcclusionGraph.GraphStorage;
import net.minecraft.client.renderer.SectionOcclusionGraph.Node;
import net.minecraft.client.renderer.SectionOcclusionGraph.SectionToNodeMap;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;

/**
 * Takes over parts of vanilla's section visibility graph on three fronts: it runs the full
 * visibility walk on a dedicated low-priority executor so long view distances cannot starve
 * terrain capture or the render thread, it replaces the walk itself with an allocation-free
 * port that produces vanilla's graph exactly, and it time-slices vanilla's incremental
 * propagation on the render thread through a per-frame budget so a chunk-load burst cannot
 * stall a frame.
 *
 * <p>Frustum culling of the reached sections is vanilla's own section octree, which 26.1.2
 * builds during the walk and visits hierarchically; nothing here replaces it.
 *
 * <p>It also labels each phase for the profiler.
 */
@Mixin(SectionOcclusionGraph.class)
public abstract class ChunkRenderingDataPreparerMixin {
    private static final String rtxremix$FULL_UPDATE_LAMBDA =
            "lambda$scheduleFullUpdate$0(Lnet/minecraft/client/Camera;Lnet/minecraft/world/phys/Vec3;Z"
                    + "Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;)V";

    /** Vanilla's neighbour order; the walk must visit directions in this order. */
    @Shadow
    @Final
    private static Direction[] DIRECTIONS;

    /** Section distance beyond which vanilla runs the far-section probe, {@code 60 >> 4}. */
    @Shadow
    @Final
    private static int MINIMUM_ADVANCED_CULLING_SECTION_DISTANCE;

    /** Ray-march step of vanilla's far-section probe, {@code ceil(sqrt(3) * 16)} blocks. */
    @Shadow
    @Final
    private static double CEILED_SECTION_DIAGONAL;

    @Shadow
    private ViewArea viewArea;

    /** Vanilla's neighbour lookup: null beyond the view distance or the world's height. */
    @Shadow
    protected abstract SectionRenderDispatcher.RenderSection getRelativeFrom(
            long cameraSectionNode, SectionRenderDispatcher.RenderSection section, Direction direction);

    /** Vanilla's horizontal view-distance test between two sections. */
    @Shadow
    protected abstract boolean isInViewDistance(long cameraSectionNode, long sectionNode);

    /**
     * {@code -Drtxremix.vanillaVisibilityWalk=true} leaves the visibility walk to vanilla with
     * RTX on. The port below must produce vanilla's graph exactly; this is how to check that on
     * a live world, together with {@code -Drtxremix.logVisibleSet=true}, which logs the size and
     * a position hash of the reached-section map after every walk whenever it changes. Run the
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
    private TimeSlicedWorkQueue<Object> rtxremix$propagationQueue;

    /**
     * Created on first use rather than by a field initializer: the queue must exist
     * whichever path first reaches this graph, including vanilla resetting it while
     * the level renderer is still being set up.
     */
    private TimeSlicedWorkQueue<Object> rtxremix$queue() {
        TimeSlicedWorkQueue<Object> queue = rtxremix$propagationQueue;
        if (queue == null) {
            queue = new TimeSlicedWorkQueue<>(
                    rtxremix$PROPAGATION_BUDGET_NANOS, rtxremix$PROPAGATION_MINIMUM_POLLS, System::nanoTime);
            rtxremix$propagationQueue = queue;
        }
        return queue;
    }
    /** Seed queue of the state whose entries {@link #rtxremix$propagationQueue} holds. */
    private BlockingQueue<?> rtxremix$propagationSeeds;

    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$storageScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$frustumScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$prepareScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$graphScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$seedScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$walkScope = new ThreadLocal<>();

    @Inject(method = "waitAndReset", at = @At("HEAD"))
    private void rtxremix$storageHead(ViewArea storage, CallbackInfo ci) {
        rtxremix$open(rtxremix$storageScope, "ChunkVisibility.setStorage");
        // The initial empty state vanilla builds below takes the current buffers; size them
        // for the new storage first.
        VisibilityGraphBuffers.configure(storage != null ? storage.sections.length : 0);
    }

    @Inject(method = "waitAndReset", at = @At("RETURN"))
    private void rtxremix$storageReturn(ViewArea storage, CallbackInfo ci) {
        rtxremix$queue().clear();
        rtxremix$propagationSeeds = null;
        rtxremix$close(rtxremix$storageScope);
    }

    @Inject(method = "addSectionsInFrustum", at = @At("HEAD"))
    private void rtxremix$frustumHead(
            Frustum frustum,
            List<SectionRenderDispatcher.RenderSection> visibleSections,
            List<SectionRenderDispatcher.RenderSection> nearbyVisibleSections,
            CallbackInfo ci) {
        rtxremix$open(rtxremix$frustumScope, "ChunkVisibility.applyFrustum", rtxremix$sizeOf(visibleSections));
    }

    @Inject(method = "addSectionsInFrustum", at = @At("RETURN"))
    private void rtxremix$frustumReturn(
            Frustum frustum,
            List<SectionRenderDispatcher.RenderSection> visibleSections,
            List<SectionRenderDispatcher.RenderSection> nearbyVisibleSections,
            CallbackInfo ci) {
        rtxremix$captureCount(rtxremix$frustumScope, rtxremix$sizeOf(visibleSections));
        rtxremix$close(rtxremix$frustumScope);
    }

    @Inject(method = "update", at = @At("HEAD"))
    private void rtxremix$prepareHead(
            boolean smartCull,
            Camera camera,
            Frustum frustum,
            List<SectionRenderDispatcher.RenderSection> visibleSections,
            LongOpenHashSet loadedEmptySections,
            CallbackInfo ci) {
        rtxremix$open(rtxremix$prepareScope, "ChunkVisibility.prepare");
    }

    @Inject(method = "update", at = @At("RETURN"))
    private void rtxremix$prepareReturn(
            boolean smartCull,
            Camera camera,
            Frustum frustum,
            List<SectionRenderDispatcher.RenderSection> visibleSections,
            LongOpenHashSet loadedEmptySections,
            CallbackInfo ci) {
        rtxremix$close(rtxremix$prepareScope);
    }

    @Redirect(
            method = "scheduleFullUpdate",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/CompletableFuture;runAsync(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;",
                    remap = false
            ))
    private CompletableFuture<Void> rtxremix$runFullUpdate(Runnable fullUpdate, Executor vanillaExecutor) {
        return CompletableFuture.runAsync(
                fullUpdate,
                MinecraftRuntime.isRtxEnabled() ? rtxremix$visibilityExecutor : vanillaExecutor);
    }

    /**
     * A full walk is about to construct its state: hand it the other buffer set. Runs for
     * vanilla's walk too, since the reused node map, waiting map and pool are what its state
     * is made of.
     */
    @Dynamic("Synthetic lambda run by scheduleFullUpdate's CompletableFuture")
    @Inject(method = rtxremix$FULL_UPDATE_LAMBDA, at = @At("HEAD"), remap = false)
    private void rtxremix$beginFullUpdate(
            Camera camera,
            Vec3 cameraPos,
            boolean smartCull,
            LongOpenHashSet emptySections,
            CallbackInfo ci) {
        VisibilityGraphBuffers.rotate();
    }

    @Inject(method = "runPartialUpdate", at = @At("HEAD"))
    private void rtxremix$graphHead(
            boolean smartCull,
            Frustum frustum,
            List<SectionRenderDispatcher.RenderSection> visibleSections,
            Vec3 cameraPos,
            LongOpenHashSet loadedEmptySections,
            CallbackInfo ci) {
        rtxremix$open(rtxremix$graphScope, "ChunkVisibility.rebuildGraph");
    }

    @Inject(method = "runPartialUpdate", at = @At("RETURN"))
    private void rtxremix$graphReturn(
            boolean smartCull,
            Frustum frustum,
            List<SectionRenderDispatcher.RenderSection> visibleSections,
            Vec3 cameraPos,
            LongOpenHashSet loadedEmptySections,
            CallbackInfo ci) {
        rtxremix$budgetHit(rtxremix$graphScope, rtxremix$queue().budgetHit());
        rtxremix$close(rtxremix$graphScope);
    }

    // Vanilla only propagates when new seeds arrived. Sections left over from a budgeted
    // slice must keep draining even on frames with no new seeds.
    @Redirect(
            method = "runPartialUpdate",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/concurrent/BlockingQueue;isEmpty()Z",
                    ordinal = 0
            ))
    private boolean rtxremix$noPropagationWork(BlockingQueue<?> seeds) {
        if (!MinecraftRuntime.isRtxEnabled()) {
            return seeds.isEmpty();
        }
        rtxremix$dropForeignPropagationWork(seeds);
        return seeds.isEmpty() && !rtxremix$queue().hasPendingWork();
    }

    // Vanilla drains the seeds into a fresh deque and walks it to completion. Handing it the
    // persistent sliced queue instead bounds the walk to this frame's budget and resumes it
    // from the same entries next frame.
    @Redirect(
            method = "runPartialUpdate",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/google/common/collect/Queues;newArrayDeque()Ljava/util/ArrayDeque;",
                    remap = false
            ))
    private ArrayDeque<Object> rtxremix$propagationWorkQueue() {
        if (!MinecraftRuntime.isRtxEnabled()) {
            rtxremix$queue().clear();
            return Queues.newArrayDeque();
        }
        rtxremix$queue().beginSlice();
        return rtxremix$queue();
    }

    /**
     * Leftover entries index into the state that produced them; a publish invalidates them.
     * Each state owns its seed queue, so the queue vanilla is about to drain identifies the
     * state it loaded for this frame. Re-reading the published state here instead could
     * observe a newer one and leave this frame's leftovers tagged as that state's own.
     */
    private void rtxremix$dropForeignPropagationWork(BlockingQueue<?> seeds) {
        if (rtxremix$propagationSeeds != seeds) {
            rtxremix$queue().clear();
            rtxremix$propagationSeeds = seeds;
        }
    }

    @Inject(method = "initializeQueueForFullUpdate", at = @At("HEAD"))
    private void rtxremix$seedHead(Camera camera, Queue<?> queue, CallbackInfo ci) {
        rtxremix$open(rtxremix$seedScope, "ChunkVisibility.seedQueue", rtxremix$sizeOf(queue));
    }

    @Inject(method = "initializeQueueForFullUpdate", at = @At("RETURN"))
    private void rtxremix$seedReturn(Camera camera, Queue<?> queue, CallbackInfo ci) {
        rtxremix$close(rtxremix$seedScope);
    }

    /**
     * Vanilla's walk allocates on every step of its far-section probe: for each neighbour of a
     * section more than three sections from the camera it ray-marches from a corner of that
     * section back toward the camera in {@link #CEILED_SECTION_DIAGONAL}-block steps, creating
     * two JOML vectors per probe and a BlockPos for the lookup of each step, and it allocates a
     * graph node per reached section. At render distance 32 that is most of the garbage the
     * collector cleans up while the game runs, and the collector's concurrent work is what
     * stretches frames. This port keeps vanilla's traversal, arithmetic and evaluation order,
     * holds the ray in doubles and one mutable position, and takes nodes from the state's
     * {@link ChunkInfoPool}, so the graph is identical and the walk allocates only what
     * vanilla's octree and waiting-chunk lists create.
     */
    @Inject(method = "runUpdates", at = @At("HEAD"), cancellable = true)
    private void rtxremix$walkVisibleGraph(
            GraphStorage storage,
            Vec3 cameraPos,
            Queue<Node> queue,
            boolean smartCull,
            Consumer<SectionRenderDispatcher.RenderSection> onSectionAdded,
            LongOpenHashSet emptySections,
            CallbackInfo ci) {
        rtxremix$open(rtxremix$walkScope, "ChunkVisibility.walkVisibleGraph", rtxremix$sizeOf(queue));
        if (!MinecraftRuntime.isRtxEnabled() || rtxremix$VANILLA_WALK) {
            return;
        }
        try {
            rtxremix$walk(storage, cameraPos, queue, smartCull, onSectionAdded, emptySections);
        } finally {
            rtxremix$close(rtxremix$walkScope);
        }
        if (rtxremix$LOG_VISIBLE_SET) rtxremix$logVisibleSet("port", storage);
        ci.cancel();
    }

    @Inject(method = "runUpdates", at = @At("RETURN"))
    private void rtxremix$walkReturn(
            GraphStorage storage,
            Vec3 cameraPos,
            Queue<Node> queue,
            boolean smartCull,
            Consumer<SectionRenderDispatcher.RenderSection> onSectionAdded,
            LongOpenHashSet emptySections,
            CallbackInfo ci) {
        rtxremix$close(rtxremix$walkScope);
        if (rtxremix$LOG_VISIBLE_SET) rtxremix$logVisibleSet("vanilla", storage);
    }

    /**
     * Order-independent signature of the reached graph: the number of reached slots and a hash
     * of each one's section position and propagation state.
     */
    private static void rtxremix$logVisibleSet(String walk, GraphStorage storage) {
        long hash = 0;
        int count = 0;
        for (Node node : storage.sectionToNodeMap.nodes) {
            if (node == null) {
                continue;
            }
            count++;
            long state = node.section.getSectionNode() * 31L
                    + ((node.directions & 0xFF) << 8 | (node.sourceDirections & 0xFF));
            hash += (state * 0x9E3779B97F4A7C15L) ^ 0x632BE59BD9B4E019L;
        }
        long signature = hash ^ ((long) count << 48);
        if (signature != rtxremix$lastVisibleSetSignature) {
            rtxremix$lastVisibleSetSignature = signature;
            MinecraftRuntime.LOGGER.info("Visible set ({} walk): {} sections, hash {}",
                    walk, count, Long.toHexString(hash));
        }
    }

    private void rtxremix$walk(
            GraphStorage storage,
            Vec3 cameraPos,
            Queue<Node> queue,
            boolean smartCull,
            Consumer<SectionRenderDispatcher.RenderSection> onSectionAdded,
            LongOpenHashSet emptySections) {
        ViewArea area = viewArea;
        SectionToNodeMap nodes = storage.sectionToNodeMap;
        Octree sectionTree = storage.sectionTree;
        Long2ObjectMap<List<SectionRenderDispatcher.RenderSection>> waitingForNeighbors = storage.chunksWaitingForNeighbors;
        LevelHeightAccessor heights = area.getLevelHeightAccessor();
        ChunkInfoPool nodePool = ((RenderableChunksBuffers) storage).rtxremix$infoPool();
        Direction[] directions = DIRECTIONS;
        int farSectionDistance = MINIMUM_ADVANCED_CULLING_SECTION_DISTANCE;
        // SectionPos.of(cameraPos), its asLong() and center(), without the two objects.
        int cameraSectionX = SectionPos.blockToSectionCoord(cameraPos.x);
        int cameraSectionY = SectionPos.blockToSectionCoord(cameraPos.y);
        int cameraSectionZ = SectionPos.blockToSectionCoord(cameraPos.z);
        long cameraSectionNode = SectionPos.asLong(cameraSectionX, cameraSectionY, cameraSectionZ);
        int cameraSectionCenterX = SectionPos.sectionToBlockCoord(cameraSectionX) + 8;
        int cameraSectionCenterY = SectionPos.sectionToBlockCoord(cameraSectionY) + 8;
        int cameraSectionCenterZ = SectionPos.sectionToBlockCoord(cameraSectionZ) + 8;
        // One position serves every probed step of every probe in the walk, where vanilla
        // allocated a fresh BlockPos per step. Sound while getRenderSectionAt only derives a
        // section key from the position it is handed; a lookup that kept or keyed by it would
        // alias every probe to the last step.
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        FarChunkProbe.GraphLookup graph = (x, y, z) -> {
            SectionRenderDispatcher.RenderSection passed = area.getRenderSectionAt(probe.set(x, y, z));
            return passed != null && nodes.get(passed) != null;
        };

        while (!queue.isEmpty()) {
            Node node = queue.poll();
            SectionRenderDispatcher.RenderSection current = node.section;
            long sectionNode = current.getSectionNode();

            // Vanilla re-reads the volatile section node here rather than reusing the one above.
            if (!emptySections.contains(current.getSectionNode())) {
                if (sectionTree.add(current)) {
                    onSectionAdded.accept(current);
                }
            } else {
                current.sectionMesh.compareAndSet(CompiledSectionMesh.UNCOMPILED, CompiledSectionMesh.EMPTY);
            }

            boolean far = Math.abs(SectionPos.x(sectionNode) - cameraSectionX) > farSectionDistance
                    || Math.abs(SectionPos.y(sectionNode) - cameraSectionY) > farSectionDistance
                    || Math.abs(SectionPos.z(sectionNode) - cameraSectionZ) > farSectionDistance;

            for (Direction direction : directions) {
                SectionRenderDispatcher.RenderSection neighbour = getRelativeFrom(cameraSectionNode, current, direction);
                if (neighbour == null || (smartCull && node.hasDirection(direction.getOpposite()))) {
                    continue;
                }
                if (smartCull && node.hasSourceDirections()) {
                    SectionMesh mesh = current.getSectionMesh();
                    boolean visibleThrough = false;
                    for (int i = 0; i < directions.length; i++) {
                        if (node.hasSourceDirection(i)
                                && mesh.facesCanSeeEachother(directions[i].getOpposite(), direction)) {
                            visibleThrough = true;
                            break;
                        }
                    }
                    if (!visibleThrough) {
                        continue;
                    }
                }
                if (smartCull && far) {
                    boolean reaches = FarChunkProbe.reachesCamera(
                            SectionPos.sectionToBlockCoord(SectionPos.x(sectionNode)),
                            SectionPos.sectionToBlockCoord(SectionPos.y(sectionNode)),
                            SectionPos.sectionToBlockCoord(SectionPos.z(sectionNode)),
                            direction.getAxis(),
                            cameraSectionCenterX, cameraSectionCenterY, cameraSectionCenterZ,
                            cameraPos.x, cameraPos.y, cameraPos.z,
                            CEILED_SECTION_DIAGONAL,
                            heights.getMaxY(), heights.getMinY(),
                            graph);
                    if (!reaches) {
                        continue;
                    }
                }

                Node existing = nodes.get(neighbour);
                if (existing != null) {
                    existing.addSourceDirection(direction);
                } else {
                    Node discovered = nodePool.acquire(neighbour, direction, node.step + 1);
                    discovered.setDirections(node.directions, direction);
                    if (neighbour.hasAllNeighbors()) {
                        queue.add(discovered);
                        nodes.put(neighbour, discovered);
                    } else if (isInViewDistance(cameraSectionNode, neighbour.getSectionNode())) {
                        nodes.put(neighbour, discovered);
                        long chunkNode = SectionPos.sectionToChunk(neighbour.getSectionNode());
                        List<SectionRenderDispatcher.RenderSection> waiting = waitingForNeighbors.get(chunkNode);
                        if (waiting == null) {
                            waiting = new ArrayList<>();
                            waitingForNeighbors.put(chunkNode, waiting);
                        }
                        waiting.add(neighbour);
                    }
                }
            }
        }
    }

    private static int rtxremix$sizeOf(List<?> values) {
        return values == null ? -1 : values.size();
    }

    private static int rtxremix$sizeOf(Queue<?> values) {
        return values == null ? -1 : values.size();
    }

    private static void rtxremix$open(ThreadLocal<ArrayDeque<ProfileScope>> holder, String phaseName) {
        rtxremix$open(holder, phaseName, -1);
    }

    private static void rtxremix$open(ThreadLocal<ArrayDeque<ProfileScope>> holder, String phaseName, int captureCount) {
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

    private static void rtxremix$budgetHit(ThreadLocal<ArrayDeque<ProfileScope>> holder, boolean budgetHit) {
        if (!ProfileScope.isDeepProfilingEnabled() || !budgetHit) {
            return;
        }
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack != null && !stack.isEmpty()) {
            stack.peek().budgetHit(true);
        }
    }

    private static void rtxremix$close(ThreadLocal<ArrayDeque<ProfileScope>> holder) {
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
}
