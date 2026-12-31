/*
 * SPDX-FileCopyrightText: Copyright (c) 2024-2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.mixin;

import com.nvidia.rtxremix.minecraft.terrain.visibility.BuiltChunkStorageSectionAccess;
import com.nvidia.rtxremix.minecraft.terrain.capture.RegionBuilderRelease;
import com.nvidia.rtxremix.minecraft.terrain.WorldRendererTerrainAccess;
import com.nvidia.rtxremix.minecraft.profiling.ProfileScope;
import com.nvidia.rtxremix.minecraft.MinecraftRuntime;
import com.nvidia.rtxremix.minecraft.RemixRenderer;
import com.nvidia.rtxremix.minecraft.cloud.WorldRendererCloudAccess;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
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
import java.util.SortedSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;

/**
 * Reroutes vanilla's world render into the Remix capture while a Remix world is
 * active.
 *
 * <ul>
 *   <li>Entities, block entities and the block-breaking crack are captured where
 *       vanilla draws them, so each model is evaluated once rather than once per
 *       renderer. The crack's draw call differs between loaders, so each loader
 *       module wraps its own.</li>
 *   <li>Vanilla's terrain groups, particle draw and cloud draw are skipped, because
 *       Remix owns that geometry. They run inside frame-graph lambdas whose names
 *       differ between loaders, so they are cancelled where they are entered:
 *       {@code ChunkSectionsToRenderMixin}, {@code ParticleManagerMixin} and
 *       {@code CloudRendererMixin}. Weather is handed over in
 *       {@code WeatherEffectRendererMixin}.</li>
 *   <li>Every vanilla render phase, the section occlusion update and section
 *       compilation are labelled for Tracy and JFR.</li>
 * </ul>
 *
 * <p>Section dirtying, the visible block-entity walk and the per-frame region
 * cache are hooked in {@code LevelRendererExtractionMixin}.
 */
@Mixin(LevelRenderer.class)
public abstract class WorldRendererMixin implements WorldRendererCloudAccess, WorldRendererTerrainAccess {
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
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;

    @Shadow
    private int visibleEntityCount;

    @Shadow
    private int ticks;

    @Shadow
    @Final
    private Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress;

    @Shadow
    protected abstract boolean shouldShowEntityOutlines();

    private ProfileScope rtxremix$profilerPhaseScope;
    private String rtxremix$profilerPhaseName;
    private int rtxremix$phaseRenderLayerCallsStart;
    private int rtxremix$phaseRenderLayerSkipsStart;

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
        Vec3 cameraPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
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
     * Captures entities where vanilla renders them, instead of rendering them twice.
     *
     * <p>Vanilla evaluates the entity model here and writes it to OpenGL. Replacing
     * this call keeps Minecraft in charge of animation, feature layers and modded
     * entity support, but sends the geometry to the Remix capture provider instead,
     * so the model is evaluated once for both renderers.
     *
     * <p>This traversal is frustum culled, so entities the camera cannot see are
     * picked up afterwards by the Remix pass, which needs them for shadows and
     * reflections.
     */
    @WrapOperation(
            method = "renderEntities",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;renderEntity(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;)V"
            ))
    private void rtxremix$captureEntityInPlace(
            LevelRenderer worldRenderer,
            Entity entity,
            double cameraX,
            double cameraY,
            double cameraZ,
            float tickDelta,
            PoseStack matrices,
            MultiBufferSource vertexConsumers,
            Operation<Void> original) {
        RemixRenderer renderer = MinecraftRuntime.renderer();
        boolean captured = renderer != null
                && renderer.renderEntityInPlace(entity, tickDelta);
        if (!captured) {
            // Remix is not drawing this entity, so vanilla's frame is what the user
            // sees and it keeps its blob shadow.
            original.call(worldRenderer, entity, cameraX, cameraY, cameraZ,
                    tickDelta, matrices, vertexConsumers);
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (!shouldShowEntityOutlines() || !client.shouldEntityAppearGlowing(entity)) {
            return;
        }
        // Vanilla hands an entity the outline provider only when the outline post-processor
        // is usable and the entity is outlined (glowing, or a player under the spectator
        // outlines key). That pass writes the framebuffer the outline shader reads, which
        // capturing for Remix does not feed, so vanilla still has to run for it. Its blob
        // shadow must not: the GL frame is composited wholesale over the traced scene, and
        // Remix already traces the real shadow, so the blob would double it.
        EntityRenderDispatcher dispatcher = client.getEntityRenderDispatcher();
        boolean hadShadows = ((EntityRenderDispatcherAccessor) dispatcher).rtxremix$getRenderShadows();
        dispatcher.setRenderShadow(false);
        try {
            original.call(worldRenderer, entity, cameraX, cameraY, cameraZ,
                    tickDelta, matrices, vertexConsumers);
        } finally {
            dispatcher.setRenderShadow(hadShadows);
        }
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void rtxremix$renderHead(CallbackInfo ci) {
        MinecraftRuntime.beginWorldRenderFrame();
        rtxremix$openJfrOnly(
                rtxremix$renderScope,
                "WorldRenderer.render",
                "Java.WorldRenderer.render.ms");
        rtxremix$transitionProfilerPhase("preamble");
        RemixRenderer renderer = MinecraftRuntime.renderer();
        if (renderer != null) {
            renderer.beginEntityFrame();
        }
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
        rtxremix$transitionProfilerPhase(name);
    }

    @Inject(method = "setupRender", at = @At("HEAD"))
    private void rtxremix$setupTerrainHead(
            Camera camera,
            Frustum frustum,
            boolean hasForcedFrustum,
            boolean spectator,
            CallbackInfo ci) {
        rtxremix$openJfrOnly(
                rtxremix$setupTerrainScope,
                "WorldRenderer.setupTerrain",
                "Java.WorldRenderer.setupTerrain.ms");
    }

    @Inject(method = "setupRender", at = @At("RETURN"))
    private void rtxremix$setupTerrainReturn(
            Camera camera,
            Frustum frustum,
            boolean hasForcedFrustum,
            boolean spectator,
            CallbackInfo ci) {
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
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;rebuildSectionSync"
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
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;rebuildSectionSync",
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
        rtxremix$phaseRenderLayerCallsStart = MinecraftRuntime.terrainGroupCalls();
        rtxremix$phaseRenderLayerSkipsStart = MinecraftRuntime.terrainGroupSkips();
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
        scope.entityCount(visibleEntityCount);
        scope.noCullBlockEntityCount(rtxremix$noCullBlockEntityCount());
        scope.blockBreakingCount(destructionProgress.size());
        scope.renderLayerCalls(MinecraftRuntime.terrainGroupCalls() - rtxremix$phaseRenderLayerCallsStart);
        scope.renderLayerSkips(MinecraftRuntime.terrainGroupSkips() - rtxremix$phaseRenderLayerSkipsStart);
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
