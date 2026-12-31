/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkStorageSectionAccess;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionBuilderRelease;
import com.nvidia.rtxremix.minecraft.cloud.WorldRendererCloudAccess;
import com.nvidia.rtxremix.minecraft.terrain.WorldRendererTerrainAccess;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.client.renderer.state.ParticlesRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;

/**
 * Reroutes vanilla's world render into the Remix capture while a Remix world is
 * active.
 *
 * <p>{@code LevelRenderer.renderLevel} culls and compiles sections, extracts the
 * frame's render state, and then executes a frame graph whose passes submit and
 * draw it. This mixin hooks the render half.
 *
 * <ul>
 *   <li>Entities and the block-breaking crack are captured where vanilla
 *       submits them, so each model is evaluated once rather than once per
 *       renderer.</li>
 *   <li>Vanilla's terrain groups, particle submit and cloud draws are
 *       skipped, because Remix owns that geometry. None of them leaves state
 *       behind: each draws into a render pass it is handed or opens itself.
 *       Weather is handed over in {@code WeatherEffectRendererMixin}.</li>
 *   <li>Remix terrain recapture is queued onto the section storage that
 *       vanilla's deferred terrain reload creates.</li>
 *   <li>Every vanilla render phase, the section occlusion update and section
 *       compilation are labelled for Tracy and JFR.</li>
 * </ul>
 *
 * <p>Section dirtying, the visible block-entity walk and the per-frame region
 * cache are hooked in {@code LevelRendererExtractionMixin}.
 */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin implements WorldRendererTerrainAccess, WorldRendererCloudAccess {
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$renderScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$setupTerrainScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$updateChunksScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$uploadScope = new ThreadLocal<>();
    private static final ThreadLocal<ArrayDeque<ProfileScope>> rtxremix$syncRebuildScope = new ThreadLocal<>();

    @Shadow
    private @Nullable SectionRenderDispatcher sectionRenderDispatcher;

    @Shadow
    private @Nullable ViewArea viewArea;

    @Shadow
    private @Nullable ClientLevel level;

    @Shadow
    private int ticks;

    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Shadow
    @Final
    private LevelRenderState levelRenderState;

    private ProfileScope rtxremix$profilerPhaseScope;
    private String rtxremix$profilerPhaseName;
    private int rtxremix$renderLayerCalls;
    private int rtxremix$renderLayerSkips;
    private int rtxremix$phaseRenderLayerCallsStart;
    private int rtxremix$phaseRenderLayerSkipsStart;
    private int rtxremix$frameEntityCount = -1;
    private int rtxremix$frameBlockEntityCount = -1;
    private int rtxremix$frameBlockBreakingCount = -1;

    @Override
    public int rtxremix$getCloudTicks() {
        return ticks;
    }

    @Override
    public void rtxremix$onNeighbourColumnInvalidated(int cx, int cz) {
        if (viewArea != null) {
            ((BuiltChunkStorageSectionAccess) viewArea).rtxremix$clearNeighbourSnapshotBits(cx, cz);
        }
    }

    @Override
    public LongSet rtxremix$builtSectionPositions() {
        LongOpenHashSet built = new LongOpenHashSet();
        if (viewArea == null) {
            return built;
        }
        for (SectionRenderDispatcher.RenderSection builtChunk : viewArea.sections) {
            if (builtChunk.getSectionMesh() == CompiledSectionMesh.UNCOMPILED) {
                continue;
            }
            built.add(builtChunk.getSectionNode());
        }
        return built;
    }

    @Override
    public LongSet rtxremix$queueSectionsForRemix(LongSet sections) {
        if (viewArea == null || sectionRenderDispatcher == null || level == null || sections.isEmpty()) {
            return LongSets.emptySet();
        }

        ArrayList<SectionRenderDispatcher.RenderSection> loadedSections = new ArrayList<>();
        for (SectionRenderDispatcher.RenderSection builtChunk : viewArea.sections) {
            long node = builtChunk.getSectionNode();
            // Same gate as vanilla's section updates: a section built before its
            // light is ready would bake bad light, and marking it clean below
            // means nothing re-flags it afterwards.
            if (sections.contains(node) && rtxremix$isLoadedLitSection(level, node)) {
                loadedSections.add(builtChunk);
            }
        }

        // The section compile queue is FIFO. Queue nearby sections first so
        // visible holes close promptly while the Remix scene repopulates.
        Vec3 cameraPos = Minecraft.getInstance().gameRenderer.getMainCamera().position();
        double cameraX = cameraPos.x;
        double cameraY = cameraPos.y;
        double cameraZ = cameraPos.z;
        loadedSections.sort(Comparator.comparingDouble(builtChunk -> {
            BlockPos origin = builtChunk.getRenderOrigin();
            double dx = origin.getX() + 8.0 - cameraX;
            double dy = origin.getY() + 8.0 - cameraY;
            double dz = origin.getZ() + 8.0 - cameraZ;
            return dx * dx + dy * dy + dz * dz;
        }));

        RenderRegionCache regionBuilder = new RenderRegionCache();
        LongOpenHashSet queued = new LongOpenHashSet(loadedSections.size());
        try {
            for (SectionRenderDispatcher.RenderSection builtChunk : loadedSections) {
                builtChunk.rebuildSectionAsync(regionBuilder);
                // Prevent compileSections from queueing this same slot a second
                // time when it next walks vanilla's visible section list.
                builtChunk.setNotDirty();
                queued.add(builtChunk.getSectionNode());
            }
        } finally {
            ((RegionBuilderRelease) regionBuilder).rtxremix$releaseSnapshots();
        }
        return queued;
    }

    private static boolean rtxremix$isLoadedLitSection(ClientLevel level, long section) {
        int cx = SectionPos.x(section);
        int sy = SectionPos.y(section);
        int cz = SectionPos.z(section);
        LevelChunk worldChunk = level.getChunkSource().getChunk(cx, cz, false);
        if (worldChunk == null) {
            return false;
        }
        int sectionIndex = worldChunk.getSectionIndexFromSectionY(sy);
        if (sectionIndex < 0
                || sectionIndex >= worldChunk.getSectionsCount()
                || worldChunk.getSection(sectionIndex).hasOnlyAir()) {
            return false;
        }
        LevelLightEngine lightingProvider = level.getLightEngine();
        return lightingProvider.lightOnInColumn(SectionPos.getZeroNode(section));
    }

    @Override
    public void rtxremix$scheduleResidentSectionRebuild(int cx, int sy, int cz) {
        ((BuiltChunkStorageSectionAccess) viewArea).rtxremix$scheduleRebuildIfResident(cx, sy, cz);
    }

    /**
     * Skips vanilla's submit of entities Remix captured in place.
     *
     * <p>Vanilla evaluates an entity's model when its extracted render state is
     * submitted. Entities Remix draws were captured from that same state where
     * vanilla extracted them, so vanilla's submit is skipped and each model is
     * evaluated once rather than once per renderer. Minecraft stays in charge of
     * extraction, animation, feature layers and modded entity support.
     *
     * <p>Extraction is frustum culled, so entities the camera cannot see are
     * picked up afterwards by the Remix pass, which needs them for shadows and
     * reflections.
     */
    @WrapOperation(
            method = "submitEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"
            ))
    private void rtxremix$skipEntitiesCapturedInPlace(
            EntityRenderDispatcher dispatcher,
            EntityRenderState state,
            CameraRenderState camera,
            double x,
            double y,
            double z,
            PoseStack matrices,
            SubmitNodeCollector collector,
            Operation<Void> original,
            @Local(argsOnly = true) LevelRenderState levelState) {
        RemixRenderer renderer = MinecraftRuntime.renderer();
        boolean captured = renderer != null && renderer.isEntityCapturedInPlace(state);
        if (!captured) {
            // Remix is not drawing this entity, so vanilla's frame is what the user
            // sees and it keeps its blob shadow.
            original.call(dispatcher, state, camera, x, y, z, matrices, collector);
            return;
        }
        if (!levelState.haveGlowingEntities || state.outlineColor == EntityRenderState.NO_OUTLINE) {
            return;
        }
        // Vanilla keeps an entity's outline submits only while the outline
        // post-processor is in use and the entity is outlined (glowing, or a
        // player under the spectator outlines key). That pass writes the target
        // the outline shader reads, which capturing for Remix does not feed, so
        // vanilla still has to submit it. Its blob shadow must not be: the GL
        // frame is composited wholesale over the traced scene, and Remix already
        // traces the real shadow, so the blob would double it.
        List<EntityRenderState.ShadowPiece> shadow = new ArrayList<>(state.shadowPieces);
        state.shadowPieces.clear();
        try {
            original.call(dispatcher, state, camera, x, y, z, matrices, collector);
        } finally {
            state.shadowPieces.addAll(shadow);
        }
    }

    /**
     * Vanilla culls, compiles and extracts the frame inside {@code renderLevel}, so the
     * world-render frame opens at its head: pending world and resource invalidation is
     * applied before sections are compiled, and the entity capture window opens before
     * entities are captured where vanilla extracts them.
     */
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void rtxremix$renderHead(CallbackInfo ci) {
        MinecraftRuntime.beginWorldRenderFrame();
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (renderer != null) {
            renderer.beginEntityFrame();
        }
        rtxremix$openJfrOnly(
                rtxremix$renderScope,
                "WorldRenderer.render",
                "Java.WorldRenderer.render.ms");
        rtxremix$renderLayerCalls = 0;
        rtxremix$renderLayerSkips = 0;
        rtxremix$transitionProfilerPhase("preamble");
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void rtxremix$renderReturn(CallbackInfo ci) {
        rtxremix$closeProfilerPhase();
        rtxremix$close(rtxremix$renderScope);
        ProfileScope.markWorldRenderEnd();
        MinecraftRuntime.markFrameReady();
    }

    @WrapOperation(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V"
            ))
    private void rtxremix$mirrorVanillaProfilerPhase(
            ProfilerFiller profiler,
            String name,
            Operation<Void> original) {
        original.call(profiler, name);
        if ("setupFrameGraph".equals(name)) {
            // Extraction just filled these lists and the end of the frame clears them,
            // so the counts the phase annotations report are taken here.
            rtxremix$frameEntityCount = levelRenderState.entityRenderStates.size();
            rtxremix$frameBlockEntityCount = levelRenderState.blockEntityRenderStates.size();
            rtxremix$frameBlockBreakingCount = levelRenderState.blockBreakingRenderStates.size();
        }
        rtxremix$transitionProfilerPhase(name);
    }

    @WrapOperation(
            method = {"lambda$addMainPass$1", "method_62214"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;)V"
            ))
    private void rtxremix$skipVanillaTerrainGroup(
            ChunkSectionsToRender sections,
            ChunkSectionLayerGroup group,
            Operation<Void> original) {
        rtxremix$renderLayerCalls++;
        if (MinecraftRuntime.isRemixWorldRendering()) {
            rtxremix$renderLayerSkips++;
            return;
        }
        original.call(sections, group);
    }

    @WrapOperation(
            method = {"lambda$addParticlesPass$2", "method_62213"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/state/ParticlesRenderState;submit(Lnet/minecraft/client/renderer/SubmitNodeStorage;Lnet/minecraft/client/renderer/state/CameraRenderState;)V"
            ))
    private void rtxremix$skipVanillaParticleDraw(
            ParticlesRenderState particles,
            SubmitNodeStorage collector,
            CameraRenderState camera,
            Operation<Void> original) {
        if (MinecraftRuntime.shouldDrawVanillaParticles()) {
            original.call(particles, collector, camera);
        }
    }

    @WrapOperation(
            method = {"lambda$addCloudsPass$3", "method_62205"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/CloudRenderer;render(ILnet/minecraft/client/CloudStatus;FLnet/minecraft/world/phys/Vec3;F)V"
            ))
    private void rtxremix$skipVanillaCloudDraw(
            CloudRenderer clouds,
            int color,
            CloudStatus status,
            float height,
            Vec3 cameraPosition,
            float cloudTicks,
            Operation<Void> original) {
        if (!rtxremix$shouldSuppressVanillaClouds()) {
            original.call(clouds, color, status, height, cameraPosition, cloudTicks);
        }
    }

    private static boolean rtxremix$shouldSuppressVanillaClouds() {
        return MinecraftRuntime.isRemixWorldRendering()
                && MinecraftRuntime.renderer()
                        .getCloudRenderer()
                        .shouldSuppressVanillaClouds();
    }

    @Inject(
            method = "cullTerrain",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;Ljava/util/List;Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;)V"
            ))
    private void rtxremix$setupTerrainHead(CallbackInfo ci) {
        rtxremix$openJfrOnly(
                rtxremix$setupTerrainScope,
                "WorldRenderer.setupTerrain",
                "Java.WorldRenderer.setupTerrain.ms");
    }

    @Inject(
            method = "cullTerrain",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(ZLnet/minecraft/client/Camera;Lnet/minecraft/client/renderer/culling/Frustum;Ljava/util/List;Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;)V",
                    shift = At.Shift.AFTER
            ))
    private void rtxremix$setupTerrainReturn(CallbackInfo ci) {
        rtxremix$close(rtxremix$setupTerrainScope);
    }

    @Inject(method = "compileSections", at = @At("HEAD"))
    private void rtxremix$updateChunksHead(Camera camera, CallbackInfo ci) {
        int dirtyLeaves = rtxremix$chunksToBatch();
        if (dirtyLeaves >= 0) {
            ProfileScope.plot("Java.Chunk.toBatchCount", dirtyLeaves);
        }
        rtxremix$open(
                rtxremix$updateChunksScope,
                "WorldRenderer.updateChunks",
                -1,
                dirtyLeaves);
    }

    @Inject(method = "compileSections", at = @At("RETURN"))
    private void rtxremix$updateChunksReturn(Camera camera, CallbackInfo ci) {
        rtxremix$close(rtxremix$updateChunksScope);
    }

    @Inject(
            method = "compileSections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;rebuildSectionSync(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;Lnet/minecraft/client/renderer/chunk/RenderRegionCache;)V"
            ),
            require = 0)
    private void rtxremix$beforeSyncRebuild(Camera camera, CallbackInfo ci) {
        rtxremix$open(
                rtxremix$syncRebuildScope,
                "WorldRenderer.updateChunks.build_near_sync",
                -1,
                rtxremix$chunksToBatch());
    }

    @Inject(
            method = "compileSections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;rebuildSectionSync(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;Lnet/minecraft/client/renderer/chunk/RenderRegionCache;)V",
                    shift = At.Shift.AFTER
            ),
            require = 0)
    private void rtxremix$afterSyncRebuild(Camera camera, CallbackInfo ci) {
        rtxremix$close(rtxremix$syncRebuildScope);
    }

    @Inject(
            method = "compileSections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadAllPendingUploads()V"
            ))
    private void rtxremix$beforeChunkUpload(Camera camera, CallbackInfo ci) {
        rtxremix$open(
                rtxremix$uploadScope,
                "WorldRenderer.updateChunks.upload",
                -1,
                -1);
    }

    @Inject(
            method = "compileSections",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadAllPendingUploads()V",
                    shift = At.Shift.AFTER
            ))
    private void rtxremix$afterChunkUpload(Camera camera, CallbackInfo ci) {
        rtxremix$close(rtxremix$uploadScope);
    }

    private int rtxremix$chunksToBatch() {
        return sectionRenderDispatcher == null ? -1 : sectionRenderDispatcher.getCompileQueueSize();
    }

    private void rtxremix$transitionProfilerPhase(String vanillaPhaseName) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            rtxremix$closeProfilerPhase();
            return;
        }
        rtxremix$closeProfilerPhase();
        rtxremix$profilerPhaseName = "WorldRenderer.phase." + rtxremix$sanitizePhase(vanillaPhaseName);
        rtxremix$phaseRenderLayerCallsStart = rtxremix$renderLayerCalls;
        rtxremix$phaseRenderLayerSkipsStart = rtxremix$renderLayerSkips;
        rtxremix$profilerPhaseScope = ProfileScope.begin(rtxremix$profilerPhaseName)
                .plotOnClose("Java." + rtxremix$profilerPhaseName + ".ms");
    }

    private void rtxremix$closeProfilerPhase() {
        ProfileScope scope = rtxremix$profilerPhaseScope;
        if (scope == null) {
            return;
        }
        rtxremix$profilerPhaseScope = null;
        rtxremix$annotateProfilerPhase(scope);
        scope.close();
    }

    private void rtxremix$annotateProfilerPhase(ProfileScope scope) {
        if (visibleSections != null) {
            int visibleChunks = visibleSections.size();
            scope.visibleChunkCount(visibleChunks);
            scope.captureCount(visibleChunks);
        }
        scope.entityCount(rtxremix$frameEntityCount);
        scope.blockEntityCount(rtxremix$frameBlockEntityCount);
        scope.blockCount(rtxremix$frameBlockEntityCount);
        scope.noCullBlockEntityCount(rtxremix$noCullBlockEntityCount());
        scope.blockBreakingCount(rtxremix$frameBlockBreakingCount);
        scope.renderLayerCalls(rtxremix$renderLayerCalls - rtxremix$phaseRenderLayerCallsStart);
        scope.renderLayerSkips(rtxremix$renderLayerSkips - rtxremix$phaseRenderLayerSkipsStart);
    }

    private static int rtxremix$noCullBlockEntityCount() {
        ClientLevel level = Minecraft.getInstance().level;
        return level == null ? -1 : level.getGloballyRenderedBlockEntities().size();
    }

    private static String rtxremix$sanitizePhase(String phase) {
        if (phase == null || phase.isBlank()) {
            return "unknown";
        }
        return phase.replace(' ', '_');
    }

    private static void rtxremix$openJfrOnly(
            ThreadLocal<ArrayDeque<ProfileScope>> holder,
            String phaseName,
            String plotName) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        rtxremix$push(holder, ProfileScope.beginJfrOnly(phaseName).plotOnClose(plotName));
    }

    private static void rtxremix$open(
            ThreadLocal<ArrayDeque<ProfileScope>> holder,
            String phaseName,
            int installCount,
            int dirtyLeaves) {
        if (!ProfileScope.isDeepProfilingEnabled()) {
            return;
        }
        ProfileScope scope = ProfileScope.begin(phaseName);
        if (installCount >= 0) {
            scope.installCount(installCount);
        }
        if (dirtyLeaves >= 0) {
            scope.dirtyLeaves(dirtyLeaves);
        }
        rtxremix$push(holder, scope);
    }

    private static void rtxremix$push(
            ThreadLocal<ArrayDeque<ProfileScope>> holder,
            ProfileScope scope) {
        ArrayDeque<ProfileScope> stack = holder.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            holder.set(stack);
        }
        stack.push(scope);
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
